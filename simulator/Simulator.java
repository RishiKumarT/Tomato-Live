import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public class Simulator {

    static final int RIDERS = 100;
    static final int RESTAURANTS = 10;
    static final int CUSTOMERS = 50;
    static final int CAPACITY = 2;
    static final double METERS_PER_SECOND = 140;
    static final double METERS_PER_DEGREE = 111_200;
    static final double IGNORED_OFFERS = 0.05;
    static final Duration OFFER_TTL = Duration.ofSeconds(30);
    static final Duration TIME_TO_FINISH = Duration.ofMinutes(4);

    record Actor(String id, String token) {
    }

    record Point(double lat, double lng) {

        String json() {
            return "{\"lat\": %.6f, \"lng\": %.6f}".formatted(lat, lng);
        }

        Point nearby(double meters) {
            var random = ThreadLocalRandom.current();
            return moved(random.nextDouble(-meters, meters), random.nextDouble(-meters, meters));
        }

        Point towards(Point target, double meters) {
            double north = (target.lat - lat) * METERS_PER_DEGREE;
            double east = (target.lng - lng) * METERS_PER_DEGREE * Math.cos(Math.toRadians(lat));
            double distance = Math.hypot(north, east);
            return distance <= meters ? target : moved(north / distance * meters, east / distance * meters);
        }

        private Point moved(double north, double east) {
            return new Point(lat + north / METERS_PER_DEGREE,
                    lng + east / METERS_PER_DEGREE / Math.cos(Math.toRadians(lat)));
        }
    }

    record Reply(int status, String body) {

        String text(String field) {
            Matcher matcher = Pattern.compile("\"" + field + "\":\"?([^\",}\\]]+)").matcher(body);
            return matcher.find() ? matcher.group(1) : null;
        }
    }

    static final class Placed {

        final String id;
        final Actor customer;
        final Point destination;
        final AtomicBoolean offered = new AtomicBoolean();
        volatile long readyAt;

        Placed(String id, Actor customer, Point destination) {
            this.id = id;
            this.customer = customer;
            this.destination = destination;
        }
    }

    static final class Delivery {

        final Placed order;
        boolean pickedUp;

        Delivery(Placed order) {
            this.order = order;
        }
    }

    final int orderCount;
    final int seconds;
    final String baseUrl;
    final String webhookSecret;
    final Point center = new Point(17.4, 78.4).nearby(300_000);
    final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
    final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10)).executor(threads).build();

    final Map<String, Placed> orders = new ConcurrentHashMap<>();
    final Map<String, String> riderByOrder = new ConcurrentHashMap<>();
    final Set<String> delivered = ConcurrentHashMap.newKeySet();
    final Queue<String> violations = new ConcurrentLinkedQueue<>();
    final Map<String, AtomicInteger> unexpected = new ConcurrentSkipListMap<>();
    final Map<String, Queue<Double>> latencies = new ConcurrentSkipListMap<>();
    final Queue<Double> offerWaits = new ConcurrentLinkedQueue<>();
    final Queue<Future<?>> lateAccepts = new ConcurrentLinkedQueue<>();
    final AtomicInteger ignored = new AtomicInteger();
    final AtomicInteger lateAcceptsRejected = new AtomicInteger();
    final AtomicInteger pings = new AtomicInteger();
    volatile Instant serverTime = Instant.EPOCH;
    volatile boolean stopped;

    Simulator(int orderCount, int seconds, String baseUrl, String webhookSecret) {
        this.orderCount = orderCount;
        this.seconds = seconds;
        this.baseUrl = baseUrl;
        this.webhookSecret = webhookSecret;
    }

    public static void main(String[] args) throws Exception {
        int orders = args.length > 0 ? Integer.parseInt(args[0]) : 300;
        int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 120;
        String url = args.length > 2 ? args[2].replaceAll("/+$", "") : "http://localhost:8080";
        boolean passed = new Simulator(orders, seconds, url, webhookSecret()).run();
        System.exit(passed ? 0 : 1);
    }

    static String webhookSecret() throws IOException {
        String name = "PAYMENT_WEBHOOK_SECRET";
        if (System.getenv(name) != null) {
            return System.getenv(name);
        }
        Path file = Path.of(".env");
        if (Files.exists(file)) {
            for (String line : Files.readAllLines(file)) {
                if (line.startsWith(name + "=")) {
                    return line.substring(name.length() + 1).strip();
                }
            }
        }
        throw new IllegalStateException("Set " + name + " to the secret of the server under test");
    }

    boolean run() throws Exception {
        System.out.printf("%d orders in %d s, %d moving riders with capacity %d, %s%n",
                orderCount, seconds, RIDERS, CAPACITY, baseUrl);
        Reply actors = post("create actors", "/api/eval/actors", null, """
                {"riders": %d, "restaurants": %d, "customers": %d, "near": %s, "rider_capacity": %d}"""
                .formatted(RIDERS, RESTAURANTS, CUSTOMERS, center.json(), CAPACITY));
        if (actors.status != 200) {
            throw new IllegalStateException("POST /api/eval/actors returned " + actors.status + " " + actors.body);
        }
        List<Actor> restaurants = actors(actors, "restaurants");
        List<Actor> customers = actors(actors, "customers");
        List<Future<?>> riders = new ArrayList<>();
        for (Actor rider : actors(actors, "riders")) {
            riders.add(threads.submit(() -> new Rider(rider).ride()));
        }

        Instant start = Instant.now();
        List<Future<?>> placing = new ArrayList<>();
        for (int i = 0; i < orderCount; i++) {
            Actor customer = customers.get(i % customers.size());
            Actor restaurant = restaurants.get(i % restaurants.size());
            Duration wait = Duration.ofMillis(i * seconds * 1000L / orderCount);
            placing.add(threads.submit(() -> {
                sleep(Duration.between(Instant.now(), start.plus(wait)));
                placeOrder(customer, restaurant);
            }));
        }
        Instant deadline = start.plusSeconds(seconds).plus(TIME_TO_FINISH);
        Instant nextReport = start;
        while (delivered.size() < orderCount && Instant.now().isBefore(deadline)) {
            if (Instant.now().isAfter(nextReport)) {
                System.out.printf("%4d s: placed %d, assigned %d, delivered %d, violations %d%n",
                        Duration.between(start, Instant.now()).toSeconds(),
                        orders.size(), riderByOrder.size(), delivered.size(), violations.size());
                nextReport = nextReport.plusSeconds(15);
            }
            sleep(Duration.ofMillis(200));
        }
        Duration took = Duration.between(start, Instant.now());
        finish(placing);
        finish(lateAccepts);
        stopped = true;
        finish(riders);
        compareWithServer();
        return report(took);
    }

    void placeOrder(Actor customer, Actor restaurant) {
        Point destination = center.nearby(2_000);
        Reply created = send("create order", "POST", "/api/orders", customer.token, """
                {"restaurant_id": "%s", "items": [{"name": "Dosa", "quantity": 2, "price": 120.50}],
                 "delivery_location": %s}""".formatted(restaurant.id, destination.json()),
                Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        if (!expect("create order", 201, created)) {
            return;
        }
        Placed order = new Placed(created.text("id"), customer, destination);
        orders.put(order.id, order);
        String event = """
                {"id": "sim-%s", "type": "payment.succeeded", "data": {"order_id": "%s", "amount": %s}}"""
                .formatted(order.id, order.id, created.text("total"));
        long now = Instant.now().getEpochSecond();
        Reply paid = send("payment webhook", "POST", "/api/payments/webhook", null, event,
                Map.of("X-Signature", "t=" + now + ",v1=" + sign(now + "." + event)));
        if (expect("payment webhook", 200, paid)) {
            order.readyAt = System.nanoTime();
            expect("mark ready", 200, status(order.id, restaurant, "READY", "mark ready"));
        }
    }

    Reply status(String order, Actor actor, String status, String name) {
        return post(name, "/api/orders/" + order + "/status", actor.token, "{\"status\": \"" + status + "\"}");
    }

    class Rider {

        final Actor actor;
        final Set<String> seenOffers = new HashSet<>();
        final List<Delivery> carrying = new ArrayList<>();
        Point position = center.nearby(2_000);

        Rider(Actor actor) {
            this.actor = actor;
        }

        void ride() {
            sleep(Duration.ofMillis(ThreadLocalRandom.current().nextInt(5_000)));
            Instant nextPing = Instant.now();
            Instant nextTick = nextPing;
            while (!stopped) {
                if (!Instant.now().isBefore(nextPing)) {
                    nextPing = nextPing.plusSeconds(5);
                    pings.incrementAndGet();
                    expect("ping", 200, post("ping", "/api/riders/" + actor.id + "/location", actor.token,
                            position.json()));
                }
                lookForOffers();
                move();
                nextTick = nextTick.plusSeconds(1);
                sleep(Duration.between(Instant.now(), nextTick));
            }
        }

        void lookForOffers() {
            Reply reply = send("get offers", "GET", "/api/riders/" + actor.id + "/offers", actor.token, null, Map.of());
            if (!expect("get offers", 200, reply)) {
                return;
            }
            Matcher offer = Pattern.compile("\"offer_id\":\"([^\"]+)\",\"order_id\":\"([^\"]+)\"").matcher(reply.body);
            List<String[]> open = new ArrayList<>();
            while (offer.find()) {
                open.add(new String[] {offer.group(1), offer.group(2)});
            }
            if (open.size() + carrying.size() > CAPACITY) {
                violations.add("rider " + actor.id + " has " + carrying.size() + " orders and " + open.size() + " offers");
            }
            for (String[] ids : open) {
                Placed order = orders.get(ids[1]);
                if (seenOffers.add(ids[0]) && order != null) {
                    answer(ids[0], order);
                }
            }
        }

        void answer(String offerId, Placed order) {
            if (order.offered.compareAndSet(false, true)) {
                offerWaits.add((System.nanoTime() - order.readyAt) / 1e6);
            }
            if (ThreadLocalRandom.current().nextDouble() < IGNORED_OFFERS) {
                ignored.incrementAndGet();
                Instant seenAt = serverTime;
                lateAccepts.add(threads.submit(() -> acceptTooLate(offerId, order, seenAt)));
                return;
            }
            Future<Reply> doubleTap = threads.submit(() -> accept(offerId));
            Reply reply = accept(offerId);
            expect("second accept tap", reply.status, get(doubleTap));
            if (!expect("accept offer", 200, reply)) {
                return;
            }
            assigned(order);
            carrying.add(new Delivery(order));
            if (carrying.size() > CAPACITY) {
                violations.add("rider " + actor.id + " carries " + carrying.size() + " orders");
            }
        }

        void acceptTooLate(String offerId, Placed order, Instant seenAt) {
            while (serverTime.isBefore(seenAt.plus(OFFER_TTL).plusSeconds(2))) {
                sleep(Duration.ofMillis(100));
            }
            Reply reply = accept(offerId);
            if (reply.status == 409) {
                lateAcceptsRejected.incrementAndGet();
            } else {
                violations.add("late accept of order " + order.id + " returned " + reply.status);
            }
        }

        Reply accept(String offerId) {
            return post("accept offer", "/api/riders/" + actor.id + "/offers/" + offerId + "/accept", actor.token, "");
        }

        void assigned(Placed order) {
            String other = riderByOrder.putIfAbsent(order.id, actor.id);
            if (other != null && !other.equals(actor.id)) {
                violations.add("order " + order.id + " assigned to " + other + " and " + actor.id);
            }
        }

        void move() {
            if (carrying.isEmpty()) {
                return;
            }
            Delivery next = carrying.stream().filter(delivery -> !delivery.pickedUp).findFirst()
                    .orElse(carrying.getFirst());
            Point target = next.pickedUp ? next.order.destination : center;
            position = position.towards(target, METERS_PER_SECOND);
            if (!position.equals(target)) {
                return;
            }
            String status = next.pickedUp ? "DELIVERED" : "PICKED_UP";
            if (!expect(status, 200, status(next.order.id, actor, status, "pick up / deliver"))) {
                return;
            }
            if (next.pickedUp) {
                carrying.remove(next);
                delivered.add(next.order.id);
            }
            next.pickedUp = true;
        }
    }

    void compareWithServer() throws Exception {
        List<Future<?>> checks = new ArrayList<>();
        for (Placed order : orders.values()) {
            checks.add(threads.submit(() -> {
                Reply reply = send("get order", "GET", "/api/orders/" + order.id, order.customer.token, null, Map.of());
                String rider = riderByOrder.get(order.id);
                if (expect("get order", 200, reply) && rider != null && !rider.equals(reply.text("rider_id"))) {
                    violations.add("order " + order.id + " was accepted by " + rider + " but belongs to "
                            + reply.text("rider_id"));
                }
            }));
        }
        finish(checks);
    }

    boolean report(Duration took) {
        boolean passed = delivered.size() == orderCount && violations.isEmpty();
        System.out.printf("%nDelivered            %d of %d in %d s%n", delivered.size(), orderCount, took.toSeconds());
        System.out.printf("Assignments          %d orders to %d riders%n", riderByOrder.size(),
                new HashSet<>(riderByOrder.values()).size());
        System.out.printf("Violations           %d (two riders for one order, or a rider over capacity)%n",
                violations.size());
        violations.stream().limit(10).forEach(violation -> System.out.println("  " + violation));
        System.out.printf("Ignored offers       %d, of which %d were accepted too late and rejected%n",
                ignored.get(), lateAcceptsRejected.get());
        System.out.printf("Location pings       %d%n", pings.get());
        System.out.printf("Unexpected replies   %s%n%n", unexpected.isEmpty() ? "none" : unexpected);
        System.out.printf("%-26s %7s %8s %8s %8s%n", "Latency in ms", "count", "p50", "p95", "max");
        print("READY to first offer *", offerWaits);
        latencies.forEach(this::print);
        System.out.printf("* includes up to a second until the rider next looks for offers%n%n%s%n",
                passed ? "PASSED" : "FAILED");
        return passed;
    }

    void print(String name, Collection<Double> values) {
        List<Double> sorted = values.stream().sorted().toList();
        if (!sorted.isEmpty()) {
            System.out.printf("%-26s %7d %8.0f %8.0f %8.0f%n", name, sorted.size(), sorted.get(sorted.size() / 2),
                    sorted.get((int) (sorted.size() * 0.95)), sorted.getLast());
        }
    }

    boolean expect(String what, int status, Reply reply) {
        if (reply.status != status) {
            unexpected.computeIfAbsent(what + " " + reply.status, key -> new AtomicInteger()).incrementAndGet();
        }
        return reply.status == status;
    }

    Reply post(String name, String path, String token, String body) {
        return send(name, "POST", path, token, body, Map.of());
    }

    Reply send(String name, String method, String path, String token, String body, Map<String, String> headers) {
        var request = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .method(method, body == null ? BodyPublishers.noBody() : BodyPublishers.ofString(body));
        headers.forEach(request::header);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        for (int attempt = 1; ; attempt++) {
            long started = System.nanoTime();
            try {
                HttpResponse<String> response = http.send(request.build(), BodyHandlers.ofString());
                latencies.computeIfAbsent(name, key -> new ConcurrentLinkedQueue<>())
                        .add((System.nanoTime() - started) / 1e6);
                response.headers().firstValue("Date").ifPresent(date -> serverTime =
                        ZonedDateTime.parse(date, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
                return new Reply(response.statusCode(), response.body());
            } catch (IOException ex) {
                unexpected.computeIfAbsent("network error: " + ex.getMessage(), key -> new AtomicInteger()).incrementAndGet();
                if (attempt == 5) {
                    return new Reply(0, "");
                }
                sleep(Duration.ofMillis(200));
            } catch (InterruptedException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes()));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static List<Actor> actors(Reply reply, String kind) {
        Matcher list = Pattern.compile("\"" + kind + "\":\\[(.*?)]").matcher(reply.body);
        List<Actor> actors = new ArrayList<>();
        if (list.find()) {
            Matcher actor = Pattern.compile("\"id\":\"([^\"]+)\",\"token\":\"([^\"]+)\"").matcher(list.group(1));
            while (actor.find()) {
                actors.add(new Actor(actor.group(1), actor.group(2)));
            }
        }
        return actors;
    }

    static void finish(Collection<Future<?>> tasks) throws Exception {
        for (Future<?> task : tasks) {
            task.get();
        }
    }

    static <T> T get(Future<T> future) {
        try {
            return future.get();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    static void sleep(Duration duration) {
        if (duration.isPositive()) {
            try {
                Thread.sleep(duration);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
