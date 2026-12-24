package com.tomatolive.location;

import static com.tomatolive.TestApi.statusOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.tomatolive.IntegrationTest;
import com.tomatolive.TestApi;
import com.tomatolive.TestApi.TestActor;
import com.tomatolive.common.GeoPoint;
import com.tomatolive.location.dto.NearbyRider;
import com.tomatolive.location.repository.RiderLocationRepository;
import com.tomatolive.location.service.RiderLocationService;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
class RiderLocationTest {

    private static final double KM_PER_DEGREE_LAT = 111.2;

    @Autowired
    RestTestClient http;

    @Autowired
    RiderLocationService locations;

    @Autowired
    RiderLocationRepository repository;

    @Autowired
    StringRedisTemplate redis;

    TestApi api;
    GeoPoint center;

    @BeforeEach
    void pickAnEmptyArea() {
        api = new TestApi(http);
        var random = ThreadLocalRandom.current();
        center = new GeoPoint(random.nextDouble(-60, 10), random.nextDouble(-170, 60));
    }

    @Test
    void findsOnlineRidersInTheRadiusNearestFirst() {
        TestActor far = riderAt(4);
        TestActor near = riderAt(1);
        TestActor middle = riderAt(2);
        riderAt(6);

        List<NearbyRider> found = locations.nearestOnline(center, 5, 10);
        assertThat(found).extracting(NearbyRider::id).containsExactly(near.id(), middle.id(), far.id());
        assertThat(found.getFirst().distanceKm()).isCloseTo(1, within(0.02));
        assertThat(locations.nearestOnline(center, 5, 2)).extracting(NearbyRider::id)
                .containsExactly(near.id(), middle.id());
    }

    @Test
    void aMovingRiderHasOnlyOnePosition() {
        TestActor rider = riderAt(4);
        ping(rider, 1, null);
        assertThat(locations.nearestOnline(center, 5, 10)).singleElement()
                .satisfies(found -> assertThat(found.distanceKm()).isCloseTo(1, within(0.02)));
    }

    @Test
    void aRiderSilentForMoreThanSixtySecondsIsOfflineUntilTheNextPing() {
        TestActor rider = riderAt(1);
        silence(rider, 58);
        assertThat(locations.nearestOnline(center, 5, 10)).hasSize(1);
        silence(rider, 3);
        assertThat(locations.nearestOnline(center, 5, 10)).isEmpty();
        ping(rider, 1, null);
        assertThat(locations.nearestOnline(center, 5, 10)).hasSize(1);
    }

    @Test
    void anOfflineRiderDoesNotUseUpTheLimit() {
        TestActor offline = riderAt(1);
        TestActor online = riderAt(2);
        silence(offline, 61);
        assertThat(locations.nearestOnline(center, 5, 1)).extracting(NearbyRider::id).containsExactly(online.id());
    }

    @Test
    void anOutOfOrderPingIsIgnored() {
        TestActor rider = api.rider();
        Instant now = Instant.now();
        assertThat(ping(rider, 2, now)).isTrue();
        assertThat(ping(rider, 4, now.minusSeconds(5))).isFalse();
        assertThat(distanceOf(rider)).isCloseTo(2, within(0.02));
        assertThat(ping(rider, 1, now.plusSeconds(5))).isTrue();
        assertThat(distanceOf(rider)).isCloseTo(1, within(0.02));
    }

    @Test
    void aPhoneWithASlowClockIsStillAccepted() {
        TestActor rider = riderAt(4);
        Instant slow = Instant.now().minusSeconds(120);
        assertThat(ping(rider, 2, slow)).isTrue();
        assertThat(ping(rider, 1, slow.plusSeconds(5))).isTrue();
        assertThat(distanceOf(rider)).isCloseTo(1, within(0.02));
        assertThat(ping(rider, 3, slow)).isFalse();
    }

    @Test
    void theNewestPingWinsWhenManyArriveAtOnceInAnyOrder() throws Exception {
        TestActor rider = api.rider();
        try (var pool = Executors.newFixedThreadPool(16)) {
            for (int round = 0; round < 20; round++) {
                Instant base = Instant.now().plusSeconds(round);
                List<Integer> order = IntStream.rangeClosed(1, 40).boxed().collect(Collectors.toList());
                Collections.shuffle(order);
                List<Callable<Boolean>> pings = order.stream().<Callable<Boolean>>map(i -> () ->
                        repository.record(rider.id(), latAt(i / 10.0), center.lng(), base.plusMillis(i))).toList();
                pool.invokeAll(pings).forEach(result -> assertThat(result.resultNow()).isNotNull());
                assertThat(distanceOf(rider)).as("round %d", round).isCloseTo(4, within(0.02));
            }
        }
    }

    @Test
    void onlyTheRiderMaySendTheirPosition() {
        TestActor rider = api.rider();
        String path = "/api/riders/" + rider.id() + "/location";
        api.post(path, null, body(1, null)).expectStatus().isUnauthorized();
        api.post(path, api.rider().token(), body(1, null)).expectStatus().isForbidden();
        TestActor customer = api.customer();
        api.post("/api/riders/" + customer.id() + "/location", customer.token(), body(1, null))
                .expectStatus().isForbidden();
        assertThat(locations.nearestOnline(center, 5, 10)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"lat\": 17.4}", "{\"lat\": 86, \"lng\": 78}", "{\"lat\": 17, \"lng\": 181}",
            "{\"lat\": \"x\", \"lng\": 78}", "{\"lat\": \"NaN\", \"lng\": 78}",
            "{\"lat\": 17, \"lng\": 78, \"recorded_at\": \"2099-01-01T00:00:00Z\"}",
            "{\"lat\": 17, \"lng\": 78, \"recorded_at\": \"yesterday\"}"})
    void rejectsInvalidPings(String body) {
        TestActor rider = api.rider();
        api.post("/api/riders/" + rider.id() + "/location", rider.token(), body).expectStatus().isBadRequest()
                .expectBody().jsonPath("$.error.code").exists();
    }

    @Test
    void evalRidersStartOnlineNearTheGivenPoint() {
        api.post("/api/eval/actors", null, """
                {"riders": 25, "near": {"lat": %s, "lng": %s}}""".formatted(center.lat(), center.lng()))
                .expectStatus().isOk();
        assertThat(locations.nearestOnline(center, 2.1, 100)).hasSize(25);
    }

    @Test
    void adminsCanListNearbyRidersAndOthersCannot() {
        TestActor rider = riderAt(1);
        String path = "/api/ops/riders/nearby?lat=" + center.lat() + "&lng=" + center.lng();
        api.get(path, api.adminToken()).expectStatus().isOk().expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].id").isEqualTo(rider.id().toString())
                .jsonPath("$[0].distance_km").isNumber();
        api.get(path + "&radius_km=0.5", api.adminToken()).expectBody().jsonPath("$.length()").isEqualTo(0);
        api.get(path + "&radius_km=NaN", api.adminToken()).expectStatus().isBadRequest();
        api.get("/api/ops/riders/nearby?lat=x&lng=1", api.adminToken()).expectStatus().isBadRequest();
        assertThat(statusOf(api.get(path, rider.token()))).isEqualTo(403);
    }

    @Test
    void ridersSilentForLongAreForgotten() {
        TestActor silent = riderAt(1);
        ping(silent, 1, Instant.now());
        TestActor recent = riderAt(2);
        silence(silent, 3700);
        repository.forgetSilentFor(Duration.ofHours(1));
        assertThat(redis.opsForZSet().score("riders:geo", silent.id().toString())).isNull();
        assertThat(redis.opsForHash().hasKey("riders:recorded", silent.id().toString())).isFalse();
        assertThat(redis.opsForZSet().score("riders:geo", recent.id().toString())).isNotNull();
    }

    private TestActor riderAt(double km) {
        TestActor rider = api.rider();
        ping(rider, km, null);
        return rider;
    }

    private boolean ping(TestActor rider, double km, Instant recordedAt) {
        Map<?, ?> response = api.post("/api/riders/" + rider.id() + "/location", rider.token(), body(km, recordedAt))
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody();
        return (Boolean) response.get("accepted");
    }

    private String body(double km, Instant recordedAt) {
        return "{\"lat\": " + latAt(km) + ", \"lng\": " + center.lng()
                + (recordedAt == null ? "" : ", \"recorded_at\": \"" + recordedAt + "\"") + "}";
    }

    private double latAt(double km) {
        return center.lat() + km / KM_PER_DEGREE_LAT;
    }

    private double distanceOf(TestActor rider) {
        return locations.nearestOnline(center, 10, 10).stream().filter(found -> found.id().equals(rider.id()))
                .findFirst().orElseThrow().distanceKm();
    }

    private void silence(TestActor rider, int seconds) {
        redis.opsForZSet().incrementScore("riders:seen", rider.id().toString(), -seconds * 1000.0);
    }
}
