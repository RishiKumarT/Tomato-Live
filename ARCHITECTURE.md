# Architecture

This is the approved design. [README.md](README.md) shows which parts are built.

## Overview

One Spring Boot application. PostgreSQL holds every fact that must be correct.
Redis holds live positions, which may be lost and are refilled by the next ping.

```mermaid
flowchart LR
  C[Customer] -->|orders, support| API
  R[Restaurant] -->|READY| API
  P[Payment provider] -->|signed webhook| API
  D[Rider] -->|status, accept| API
  D -->|ping every 5s| LOC[Location]
  API[REST API] -->|order + queue row, one transaction| PG[(PostgreSQL)]
  W[Dispatch worker] -->|claim, offer, expire| PG
  LOC --> RD[(Redis)]
  W -->|nearest riders| RD
  API -->|publish after commit| RD
  RD -->|pub/sub| SSE[Tracking gateway]
  SSE -->|SSE| C
  API -->|tool calls| LLM[Groq / Gemini]
```

### Modules (packages)
| Package | Owns |
|---|---|
| `auth` | users, JWT, eval hook |
| `order` | orders, state machine, idempotency, events |
| `payment` | webhook, payment events |
| `location` | pings, nearest riders, online check |
| `dispatch` | queue, offers, rider capacity |
| `tracking` | SSE, ETA |
| `support` | LLM client, tools, delay reasons |
| `ratelimit` | request limits per user and address |
| `common` | errors, config |

Features come first, so each module stays in one place. Inside a module, classes
are grouped by layer: `controller`, `service`, `repository`, `model`, `dto` and,
where needed, `config`. `common` is small, so it has no layers.

## Data model

```mermaid
erDiagram
  users ||--o| riders : is
  users ||--o| restaurants : is
  users ||--o{ orders : places
  restaurants ||--o{ orders : receives
  riders |o--o{ orders : delivers
  orders ||--|{ order_items : has
  orders ||--o{ order_events : logs
  orders ||--o{ offers : offered
  riders ||--o{ offers : gets
  orders ||--o| dispatch_queue : waits
  orders ||--o{ payment_events : paid_by
```

| Table | Important columns and constraints |
|---|---|
| `users` | role, name, unique email, password hash |
| `riders` | `capacity`, `active_load`, **`CHECK (active_load BETWEEN 0 AND capacity)`** |
| `restaurants` | lat, lng |
| `orders` | status, total, `rider_id` (one column, so one rider), a timestamp per status, `promised_at`, `refund_due`, `request_hash`, **`UNIQUE (customer_id, idempotency_key)`** |
| `order_items` | name, quantity, price |
| `order_events` | what changed, who did it, when; source for delay reasons |
| `offers` | status PENDING, ACCEPTED, EXPIRED, WITHDRAWN, RELEASED; `round`; `expires_at`. **Unique `order_id` where PENDING; unique `order_id` where ACCEPTED** |
| `dispatch_queue` | `order_id` as primary key, `ready_at`, `run_at` (when to look at it next), `round` |
| `payment_events` | provider event id as **primary key**, amount, outcome |

`active_load` = pending offers + assigned orders not yet delivered. The CHECK
stops it exceeding capacity; tests also compare it with the real count, because
a CHECK cannot detect a counter that has drifted.

Redis: `riders:geo` (positions), `riders:seen` (when the server last heard from
each rider), `riders:recorded` (`recorded_at` of the newest ping), and the
pub/sub channels `riders:pings` and `orders:changes`.

## API

| Endpoint | Who |
|---|---|
| `POST /api/auth/register`, `POST /api/auth/login` | public |
| `POST /api/admin/users` | admin; creates restaurants and riders |
| `POST /api/eval/actors` | public, env flag only |
| `POST /api/orders` | customer |
| `GET /api/orders/{id}` | owner, its restaurant, its assigned or offered rider, admin |
| `POST /api/orders/{id}/status` | depends on the transition, see State machine |
| `GET /api/orders/{id}/track` | owner, admin |
| `POST /api/riders/{id}/location` | that rider |
| `GET /api/riders/{id}/offers` | that rider |
| `POST /api/riders/{id}/offers/{offerId}/accept` | that rider |
| `POST /api/payments/webhook` | signature |
| `POST /api/support/ask` | customer |
| `GET /api/ops/riders/nearby` | admin |
| `GET /api/ops/delays` | admin |
| `/docs`, `/actuator/health` | public |

## State machine

```mermaid
stateDiagram-v2
  [*] --> PLACED
  PLACED --> ACCEPTED: payment
  ACCEPTED --> READY: restaurant
  READY --> PICKED_UP: assigned rider
  PICKED_UP --> DELIVERED: assigned rider
  PLACED --> CANCELLED
  ACCEPTED --> CANCELLED
  READY --> CANCELLED
  PICKED_UP --> CANCELLED: admin
```

| Transition | Who |
|---|---|
| PLACED to ACCEPTED | payment webhook; a later ACCEPTED from the restaurant is a no-op |
| ACCEPTED to READY | the order's restaurant |
| READY to PICKED_UP to DELIVERED | the assigned rider |
| Cancel from PLACED | customer, restaurant, admin, or the system after 15 unpaid minutes |
| Cancel from ACCEPTED | customer, restaurant, admin |
| Cancel from READY | restaurant, admin, or the system after 10 minutes without a rider |
| Cancel from PICKED_UP | admin |

Every change locks the order row (`SELECT ... FOR UPDATE`), checks the rule,
updates the order and writes an event in one transaction. Of two concurrent
changes, the second waits and is then judged against the new status.

## Dispatch

Each READY order without a rider has exactly one `dispatch_queue` row. It is
inserted in the transaction that sets READY, so the two cannot disagree.

**Worker** (every 200 ms, on every instance):
1. Claim due rows, longest due first, with `FOR UPDATE SKIP LOCKED`, and
   move `run_at` 10 seconds ahead as a lease. `SKIP LOCKED` lets several workers take different rows
   without waiting on each other.
2. Read online riders within 15 km from Redis, nearest first. Drop those with no free
   capacity or already tried this round.
3. In one short transaction per candidate: lock the order; confirm it is READY,
   unassigned and has no live offer; mark an overdue offer EXPIRED and free its
   slot; then reserve:
   ```sql
   UPDATE riders SET active_load = active_load + 1
   WHERE user_id = ? AND active_load < capacity
   ```
   One row updated: insert the offer and set `run_at = expires_at`, so the same
   queue row wakes the worker at the timeout. Zero rows: roll back and try the
   next rider.
4. All eligible riders tried: start a new round. None free: retry
   in 5 to 15 seconds, longer for orders that have waited longer.

When a slot frees up, the three oldest waiting orders near it are made due
immediately and go ahead of the rest. Everything else is taken in the order it
became due, so orders nobody can take never hold up new ones.

If an assigned rider is silent for 5 minutes before pickup, the offer becomes
RELEASED and the order returns to the queue.

An order that waits 10 minutes in the queue without a rider is cancelled by the
system and marked refund due. An open offer is always allowed to finish first.

**Accept:**
1. Lock the order, then the offer.
2. Already accepted by this rider: 200. Not PENDING: 409.
3. Compare `expires_at` with `clock_timestamp()`; late is 409. In PostgreSQL
   `now()` is the transaction's *start* time, so a request that waited for a lock
   could pass a check it should fail.
4. Set the offer ACCEPTED and `orders.rider_id`; delete the queue row; commit.

Locks are always taken in the order order, offer, rider, with one order and one
rider per transaction, which avoids deadlocks.

### Why two riders or over-capacity cannot happen
| Attempt | Stopped by |
|---|---|
| Two workers offer the same order | Order lock, then the unique pending-offer index |
| Two riders accept the same order | Order lock, then the unique accepted-offer index |
| Two orders take a rider's last slot | The conditional update runs one at a time per rider row, then the CHECK |

## Locations

A ping runs one Redis Lua script, which Redis executes without interleaving
other commands: if the ping is older than the stored one, ignore it; otherwise
save the position and time. No SQL runs per ping. Searches skip riders not heard
from for 60 seconds, so going offline does not depend on a cleanup job. Order is
judged by the phone's `recorded_at`, silence by the server's clock.

## Tracking and ETA

1. On connect: check ownership, lock the order's entry in this instance, send a
   snapshot from PostgreSQL, then add the stream. Updates wait for that lock, so
   no change falls between the two.
2. Every instance listens to two Redis channels and keeps what its own customers
   follow. The ping script publishes positions. Order changes are published after
   commit and only say "look again"; the state is read from PostgreSQL.
3. Every 10 seconds all followed orders are read again, so a lost message delays
   an update but never loses it.
4. Events: `snapshot`, `status`, `location`. Each carries the whole state: status,
   rider position, ETA and promised time.

ETA = remaining legs x 1.3 at 25 km/h, plus remaining cooking time (15 minutes),
plus the rider's earlier stops. `promised_at` is fixed at acceptance with 10
minutes of margin and defines "late".

## Payments

Verify the HMAC over the raw bytes with `MessageDigest.isEqual`, then the
timestamp, then parse. In one transaction: lock the order, compare the amount,
insert the event id (a conflict means replay, so return 200), move to ACCEPTED.
A rejected event is never stored, so a corrected retry is not mistaken for a
replay. A payment for an order that is not PLACED sets `refund_due`, and so does
cancelling a paid order.

Every 30 seconds a job cancels orders unpaid for 15 minutes. It locks them with
`SKIP LOCKED`, so it never blocks a payment in progress.

## AI support

The model may call `get_order_status` and `get_delay_reason`. Neither takes an
argument: the order is chosen and its owner checked before the model is asked, so
prompt injection cannot reach another customer's order. `status`, `eta` and
`delay_reason` in the response come from the database. An answer that claims
another status, a number not in the facts, a link or a refund is replaced by the
template. Providers are tried in order (Groq, Gemini), each with a timeout and a
pause after a failure; the template is last.

Delay reasons are set by rules, not by the model, from the time each step took:
`PAYMENT_PENDING`, `RESTAURANT_DELAY`, `NO_RIDER_AVAILABLE`, `RIDER_REASSIGNED`,
`RIDER_DELAYED`, `RIDER_OFFLINE`, `NONE`.

## Rate limiting

A token bucket per caller in Redis, taken by one atomic script, so the limit holds
with several app instances. Users are counted by id, not by address, because many
riders can share one address. Login and register are counted per address, and
support questions have a lower limit of their own to protect the AI quota. The
payment webhook and the eval hook are not limited. If Redis is down, requests pass.

## Failures

| Failure | Result |
|---|---|
| App stops mid-dispatch | Transaction rolls back; the lease ends within 10 s and another worker takes the row |
| App is down when an offer expires | The row is overdue at restart and handled first; a late accept is still rejected |
| Redis down | Pings and new offers fail and are retried; orders, payments and accepts continue |
| Redis data lost | Refilled by the next pings |
| Publish fails after commit | The 10-second refresh corrects it |
| PostgreSQL down | Requests fail with 503; nothing is half-applied |

## Technology choices

| Choice | Why | Rejected |
|---|---|---|
| PostgreSQL | Orders, riders, offers and payments change together and need transactions, row locks and constraints | MySQL: no partial unique indexes. MongoDB: nothing here needs a document store, and two databases cannot share one transaction |
| Queue as a PostgreSQL table | Commits atomically with the order | RabbitMQ, Kafka: need an outbox table as well |
| Redis | Fast position writes, nearest-rider search, pub/sub | PostGIS: a relational write per ping |
| SSE | Tracking is one-way | WebSocket: more protocol for no gain |
| Direct LLM calls | The tool loop stays visible | Spring AI |

## Measured behaviour

`simulator/Simulator.java` drives the public API with 100 moving riders that
carry up to two orders each. Riders send every accept twice and take 5% of offers
too late. One app instance on a laptop:

| | 200 orders in 60 s | 300 orders in 120 s |
|---|---|---|
| Delivered | 200 | 300 |
| Two riders for one order, or a rider over capacity | 0 | 0 |
| Late accepts rejected | 13 of 13 | 14 of 14 |
| READY to first offer, p95 | 0.30 s | 0.27 s |

## Trade-offs

- A database queue is simpler and atomic, but has a lower ceiling than a broker.
- Reserving on offer wastes slots on riders who ignore offers.
- Straight-line ETA ignores roads and traffic.
- One Redis and one PostgreSQL are single points of failure on a free host.

## Feature plan

| # | Feature | Covers |
|---|---|---|
| 1 | Project setup, CI, auth, errors, `/docs`, eval hook | M1 |
| 2 | Orders, idempotency, state machine | M2 |
| 3 | Payment webhook (dispatch needs paid orders) | M6 |
| 4 | Rider locations | M3 |
| 5 | Dispatch with repeated race tests | M4, G1 |
| 6 | Tracking and ETA | M5 |
| 7 | AI support and delay reasons | M7 |
| 8 | Simulator: 200 and 300 orders | G2 |
| 9 | Hosting, live check, README | Engineering |
| 10 | Rate limiting | Bonus |
| 11+ | Batching, surge | Bonus, if time allows |
