package com.tomatolive.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.IntegrationTest;
import com.tomatolive.TestApi;
import com.tomatolive.TestApi.TestActor;
import com.tomatolive.common.GeoPoint;
import com.tomatolive.tracking.service.TrackingHub;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@IntegrationTest
class TrackingTest {

    private static final Event CLOSED = new Event("closed", null);

    @Autowired
    RestTestClient http;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    JsonMapper json;

    @Autowired
    TrackingHub hub;

    @LocalServerPort
    int port;

    HttpClient client = HttpClient.newHttpClient();
    List<Stream> opened = new ArrayList<>();
    TestApi api;
    TestActor customer;
    TestActor restaurant;

    record Event(String name, JsonNode data) {

        String status() {
            return data.path("status").asString();
        }
    }

    class Stream {

        final BlockingQueue<Event> events = new LinkedBlockingQueue<>();
        final InputStream body;

        Stream(UUID order, String token) throws Exception {
            var response = client.send(HttpRequest.newBuilder(uri(order)).header("Authorization", "Bearer " + token)
                    .build(), HttpResponse.BodyHandlers.ofInputStream());
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/event-stream");
            body = response.body();
            Thread.startVirtualThread(this::read);
            opened.add(this);
        }

        private void read() {
            var lines = new Scanner(body, StandardCharsets.UTF_8);
            String name = null;
            while (lines.hasNextLine()) {
                String line = lines.nextLine();
                if (line.startsWith("event:")) {
                    name = line.substring(6).strip();
                } else if (line.startsWith("data:")) {
                    events.add(new Event(name, json.readTree(line.substring(5))));
                }
            }
            events.add(CLOSED);
        }

        Event next(String what, Predicate<Event> wanted) throws InterruptedException {
            Instant deadline = Instant.now().plusSeconds(5);
            while (true) {
                Event event = events.poll(Duration.between(Instant.now(), deadline).toMillis(), TimeUnit.MILLISECONDS);
                assertThat(event).as("no event: " + what).isNotNull();
                assertThat(event != CLOSED || wanted.test(CLOSED)).as("closed before: " + what).isTrue();
                if (wanted.test(event)) {
                    return event;
                }
            }
        }

        Event nextStatus(String status) throws InterruptedException {
            return next(status, event -> event != CLOSED && event.status().equals(status));
        }

        void close() throws IOException {
            body.close();
        }
    }

    @BeforeEach
    void createActors() {
        api = new TestApi(http);
        customer = api.customer();
        restaurant = api.restaurant();
    }

    @AfterEach
    void closeStreams() throws IOException {
        for (Stream stream : opened) {
            stream.close();
        }
    }

    @Test
    void theCustomerSeesEveryStepTheRiderMovingAndAShrinkingEta() throws Exception {
        TestActor rider = api.rider();
        UUID order = api.placeOrder(customer, restaurant);
        Stream stream = new Stream(order, customer.token());

        Event first = stream.events.poll(5, TimeUnit.SECONDS);
        assertThat(first.name()).isEqualTo("snapshot");
        assertThat(first.status()).isEqualTo("PLACED");
        assertThat(first.data().path("eta").isNull()).isTrue();

        api.webhook(TestApi.paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL)).expectStatus().isOk();
        Event accepted = stream.nextStatus("ACCEPTED");
        assertThat(accepted.name()).isEqualTo("status");
        assertThat(minutes(accepted)).isBetween(15L, 40L);
        assertThat(Instant.parse(accepted.data().path("promised_at").asString()))
                .isAfter(Instant.parse(accepted.data().path("eta").asString()));

        api.setStatus(order, restaurant.token(), "READY").expectStatus().isOk();
        assertThat(stream.nextStatus("READY").data().path("rider_location").isNull()).isTrue();
        api.assign(rider, order);
        Event assigned = stream.next("rider assigned", event -> event.data().path("rider_id").isString());
        assertThat(assigned.name()).isEqualTo("status");
        assertThat(assigned.data().path("rider_id").asString()).isEqualTo(rider.id().toString());
        assertThat(assigned.data().path("rider_location").path("lat").isNumber()).isTrue();

        api.setStatus(order, rider.token(), "PICKED_UP").expectStatus().isOk();
        stream.nextStatus("PICKED_UP");
        GeoPoint home = destination(order);
        long previous = Long.MAX_VALUE;
        for (double km : new double[] {6, 4, 2, 0.1}) {
            double lat = home.lat() + km / 111.2;
            ping(rider, lat, home.lng());
            Event moved = stream.next("rider at " + km + " km", event -> event.name().equals("location")
                    && Math.abs(event.data().path("rider_location").path("lat").asDouble() - lat) < 0.0001);
            assertThat(minutes(moved)).isLessThan(previous).isBetween((long) (km * 3), (long) (km * 3.2 + 2));
            previous = minutes(moved);
        }

        api.setStatus(order, rider.token(), "DELIVERED").expectStatus().isOk();
        assertThat(stream.nextStatus("DELIVERED").data().path("eta").isNull()).isTrue();
        stream.next("stream closed", event -> event == CLOSED);
    }

    @Test
    void aReconnectingCustomerGetsTheCurrentStateFirst() throws Exception {
        UUID order = api.placeOrder(customer, restaurant);
        Stream before = new Stream(order, customer.token());
        before.nextStatus("PLACED");
        before.close();
        api.webhook(TestApi.paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL)).expectStatus().isOk();

        Event first = new Stream(order, customer.token()).events.poll(5, TimeUnit.SECONDS);
        assertThat(first.name()).isEqualTo("snapshot");
        assertThat(first.status()).isEqualTo("ACCEPTED");

        api.setStatus(order, customer.token(), "CANCELLED").expectStatus().isOk();
        Stream finished = new Stream(order, customer.token());
        assertThat(finished.events.poll(5, TimeUnit.SECONDS).status()).isEqualTo("CANCELLED");
        finished.next("stream closed", event -> event == CLOSED);
    }

    @Test
    void everyViewerIsUpdatedAndClosedStreamsAreForgotten() throws Exception {
        UUID order = api.placeOrder(customer, restaurant);
        Stream phone = new Stream(order, customer.token());
        Stream laptop = new Stream(order, customer.token());
        Stream admin = new Stream(order, api.adminToken());
        api.webhook(TestApi.paymentBody("evt-" + order, order, TestApi.ORDER_TOTAL)).expectStatus().isOk();
        for (Stream stream : List.of(phone, laptop, admin)) {
            stream.nextStatus("ACCEPTED");
        }
        api.setStatus(order, customer.token(), "CANCELLED").expectStatus().isOk();
        for (Stream stream : List.of(phone, laptop, admin)) {
            stream.nextStatus("CANCELLED");
        }
        awaitNoTrackedOrders();
    }

    @Test
    void aLostMessageIsCorrectedByTheRefresh() throws Exception {
        UUID order = api.placeOrder(customer, restaurant);
        Stream stream = new Stream(order, customer.token());
        stream.nextStatus("PLACED");
        jdbc.sql("UPDATE orders SET status = 'CANCELLED', cancelled_at = now() WHERE id = ?").param(order).update();
        Event corrected = null;
        Instant deadline = Instant.now().plusSeconds(13);
        while (Instant.now().isBefore(deadline) && (corrected == null || !corrected.status().equals("CANCELLED"))) {
            corrected = stream.events.poll(13, TimeUnit.SECONDS);
        }
        assertThat(corrected.status()).isEqualTo("CANCELLED");
    }

    @Test
    void aDisconnectedClientIsForgotten() throws Exception {
        UUID order = api.acceptedOrder(customer, restaurant);
        Stream stream = new Stream(order, customer.token());
        stream.nextStatus("ACCEPTED");
        stream.close();
        awaitNoTrackedOrders();
    }

    @Test
    void onlyTheCustomerAndAdminsMayTrack() throws Exception {
        UUID order = api.placeOrder(customer, restaurant);
        assertThat(refusal(uri(order), null)).isEqualTo("401 UNAUTHORIZED");
        assertThat(refusal(uri(order), api.customer().token())).isEqualTo("403 FORBIDDEN");
        assertThat(refusal(uri(order), restaurant.token())).isEqualTo("403 FORBIDDEN");
        assertThat(refusal(uri(order), api.rider().token())).isEqualTo("403 FORBIDDEN");
        assertThat(refusal(uri(UUID.randomUUID()), customer.token())).isEqualTo("404 ORDER_NOT_FOUND");
        awaitNoTrackedOrders();
    }

    @Test
    void aTokenInTheUrlWorksOnlyForTracking() throws Exception {
        UUID order = api.placeOrder(customer, restaurant);
        String query = "?access_token=" + customer.token();
        var response = client.send(HttpRequest.newBuilder(URI.create(uri(order) + query)).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        assertThat(response.statusCode()).isEqualTo(200);
        response.body().close();
        assertThat(refusal(URI.create(uri(order) + "?access_token=wrong"), null)).isEqualTo("401 UNAUTHORIZED");
        assertThat(refusal(URI.create("http://localhost:" + port + "/api/orders/" + order + query), null))
                .isEqualTo("401 UNAUTHORIZED");
    }

    private String refusal(URI uri, String token) throws Exception {
        var request = HttpRequest.newBuilder(uri).header("Accept", "text/event-stream");
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        return response.statusCode() + " " + json.readTree(response.body()).path("error").path("code").asString();
    }

    private void awaitNoTrackedOrders() {
        Instant deadline = Instant.now().plusSeconds(35);
        while (hub.trackedOrders() > 0) {
            assertThat(Instant.now()).isBefore(deadline);
            LockSupport.parkNanos(50_000_000);
        }
    }

    private URI uri(UUID order) {
        return URI.create("http://localhost:" + port + "/api/orders/" + order + "/track");
    }

    private void ping(TestActor rider, double lat, double lng) {
        api.post("/api/riders/" + rider.id() + "/location", rider.token(),
                "{\"lat\": " + lat + ", \"lng\": " + lng + "}").expectStatus().isOk();
    }

    private GeoPoint destination(UUID order) {
        return jdbc.sql("SELECT delivery_lat, delivery_lng FROM orders WHERE id = ?").param(order)
                .query((row, n) -> new GeoPoint(row.getDouble(1), row.getDouble(2))).single();
    }

    private static long minutes(Event event) {
        return event.data().path("eta_minutes").asLong();
    }
}
