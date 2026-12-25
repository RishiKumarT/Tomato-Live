package com.tomatolive.tracking.service;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.location.dto.RiderPosition;
import com.tomatolive.tracking.dto.TrackingUpdate;
import com.tomatolive.tracking.service.TrackingService.State;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class TrackingHub implements SmartLifecycle {

    private final TrackingService tracking;
    private final Map<UUID, TrackedOrder> tracked = new ConcurrentHashMap<>();
    private volatile boolean running;

    TrackingHub(TrackingService tracking) {
        this.tracking = tracking;
    }

    private static final class TrackedOrder {

        private final ReentrantLock lock = new ReentrantLock();
        private final Set<TrackingStream> streams = new HashSet<>();
        private volatile State state;
        private boolean closed;
    }

    public SseEmitter open(Actor actor, UUID orderId) {
        tracking.requireMayTrack(actor, orderId);
        while (true) {
            TrackedOrder order = tracked.computeIfAbsent(orderId, id -> new TrackedOrder());
            order.lock.lock();
            try {
                if (order.closed) {
                    continue;
                }
                return addStream(orderId, order);
            } finally {
                order.lock.unlock();
            }
        }
    }

    private SseEmitter addStream(UUID orderId, TrackedOrder order) {
        try {
            order.state = tracking.load(List.of(orderId)).get(orderId);
            var holder = new TrackingStream[1];
            var stream = new TrackingStream(() -> remove(orderId, order, holder[0]));
            holder[0] = stream;
            order.streams.add(stream);
            stream.send("snapshot", tracking.describe(order.state), order.state.facts().isFinal());
            return stream.start();
        } finally {
            closeIfUnused(orderId, order);
        }
    }

    public void onPing(String message) {
        RiderPosition position = RiderPosition.parse(message);
        tracked.values().stream().filter(isCarriedBy(position.riderId())).forEach(order -> {
            order.lock.lock();
            try {
                RiderPosition last = order.state.position();
                if (last == null || position.seenAt().isAfter(last.seenAt())) {
                    order.state = new State(order.state.facts(), position);
                    send(order, "location");
                }
            } finally {
                order.lock.unlock();
            }
        });
    }

    public void onOrderChange(String message) {
        String[] ids = message.split(" ");
        Set<UUID> affected = new HashSet<>();
        affected.add(UUID.fromString(ids[0]));
        if (!ids[1].equals("null")) {
            Predicate<TrackedOrder> sameRider = isCarriedBy(UUID.fromString(ids[1]));
            tracked.forEach((id, order) -> {
                if (sameRider.test(order)) {
                    affected.add(id);
                }
            });
        }
        affected.retainAll(tracked.keySet());
        affected.forEach(id -> refresh(Set.of(id)));
    }

    @Scheduled(fixedDelayString = "${app.tracking.refresh-interval}")
    void refreshAll() {
        refresh(Set.copyOf(tracked.keySet()));
    }

    private void refresh(Set<UUID> orderIds) {
        if (orderIds.isEmpty()) {
            return;
        }
        Map<UUID, State> bulk = orderIds.size() == 1 ? null : tracking.load(orderIds);
        for (UUID id : orderIds) {
            TrackedOrder order = tracked.get(id);
            if (order == null) {
                continue;
            }
            order.lock.lock();
            try {
                if (order.closed || order.state == null) {
                    continue;
                }
                State before = order.state;
                State now = bulk == null ? tracking.load(List.of(id)).get(id) : bulk.get(id);
                if (bulk != null && !before.facts().equals(now.facts())) {
                    now = tracking.load(List.of(id)).get(id);
                }
                order.state = now.withNewerPositionOf(before);
                send(order, changed(before, now) ? "status" : "location");
            } finally {
                order.lock.unlock();
            }
        }
    }

    private static boolean changed(State before, State now) {
        return before.facts().status() != now.facts().status()
                || !Objects.equals(before.facts().riderId(), now.facts().riderId());
    }

    private void send(TrackedOrder order, String event) {
        TrackingUpdate update = tracking.describe(order.state);
        boolean last = order.state.facts().isFinal();
        List.copyOf(order.streams).forEach(stream -> stream.send(event, update, last));
    }

    private void remove(UUID orderId, TrackedOrder order, TrackingStream stream) {
        order.lock.lock();
        try {
            order.streams.remove(stream);
            closeIfUnused(orderId, order);
        } finally {
            order.lock.unlock();
        }
    }

    private void closeIfUnused(UUID orderId, TrackedOrder order) {
        if (order.streams.isEmpty()) {
            order.closed = true;
            tracked.remove(orderId, order);
        }
    }

    private static Predicate<TrackedOrder> isCarriedBy(UUID rider) {
        return order -> {
            State state = order.state;
            return state != null && rider.equals(state.facts().riderId()) && !state.facts().isFinal();
        };
    }

    public int trackedOrders() {
        return tracked.size();
    }

    @Override
    public void start() {
        running = true;
    }

    @Override
    public void stop() {
        running = false;
        tracked.values().forEach(order -> {
            order.lock.lock();
            try {
                List.copyOf(order.streams).forEach(TrackingStream::close);
            } finally {
                order.lock.unlock();
            }
        });
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
