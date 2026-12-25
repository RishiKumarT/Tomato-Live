package com.tomatolive.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.TestApi.TestActor;
import com.tomatolive.dispatch.repository.DispatchQueueRepository;
import com.tomatolive.dispatch.service.SilentRiderJob;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionTemplate;

class DispatchTest extends DispatchTestBase {

    @Autowired
    DispatchQueueRepository queue;

    @Autowired
    SilentRiderJob silentRiders;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    TransactionTemplate transaction;

    @Test
    void theNearestRiderGetsTheOfferAndTakesTheOrder() {
        TestActor far = riderAt(3);
        TestActor near = riderAt(1);
        UUID order = api.readyOrder(customer, restaurant);
        UUID offer = api.awaitOffer(near, order);

        api.get("/api/riders/" + near.id() + "/offers", near.token()).expectBody()
                .json("{\"offers\": [{\"offer_id\": \"" + offer + "\", \"order_id\": \"" + order + "\"}]}");
        assertThat(api.offersByOrder(far)).isEmpty();
        assertThat(load(near)).isOne();
        api.get("/api/orders/" + order, near.token()).expectStatus().isOk();
        api.get("/api/orders/" + order, far.token()).expectStatus().isForbidden();
        api.setStatus(order, near.token(), "PICKED_UP").expectStatus().isForbidden();

        api.accept(near, offer).expectStatus().isOk().expectBody()
                .jsonPath("$.order_id").isEqualTo(order.toString()).jsonPath("$.status").isEqualTo("ACCEPTED");
        api.accept(near, offer).expectStatus().isOk();
        assertThat(riderOf(order)).isEqualTo(near.id());
        assertThat(api.offersByOrder(near)).isEmpty();
        api.setStatus(order, near.token(), "PICKED_UP").expectStatus().isOk();
        assertThat(load(near)).isOne();
        api.setStatus(order, near.token(), "DELIVERED").expectStatus().isOk();
        assertThat(load(near)).isZero();
    }

    @Test
    void anOrderIsNotOfferedBeforeItIsReady() throws InterruptedException {
        TestActor rider = riderAt(1);
        api.acceptedOrder(customer, restaurant);
        Thread.sleep(600);
        assertThat(api.offersByOrder(rider)).isEmpty();
    }

    @Test
    void aLateAcceptIsRejectedAndTheOrderMovesToTheNextRider() {
        TestActor first = riderAt(1);
        TestActor second = riderAt(2);
        UUID order = api.readyOrder(customer, restaurant);
        UUID late = api.awaitOffer(first, order);
        expireOffers(order);

        api.accept(first, late).expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.error.code").isEqualTo("OFFER_NOT_AVAILABLE");
        assertThat(api.offersByOrder(first)).isEmpty();
        makeDue(order);
        UUID next = api.awaitOffer(second, order);
        assertThat(load(first)).isZero();
        api.accept(first, late).expectStatus().isEqualTo(409);
        api.accept(second, next).expectStatus().isOk();
        api.accept(first, late).expectStatus().isEqualTo(409);
        assertThat(riderOf(order)).isEqualTo(second.id());
    }

    @Test
    void everyRiderIsTriedBeforeTheSameOneAgain() {
        TestActor first = riderAt(1);
        TestActor second = riderAt(2);
        TestActor third = riderAt(3);
        UUID order = api.readyOrder(customer, restaurant);
        for (TestActor expected : new TestActor[] {first, second, third, first, second}) {
            api.awaitOffer(expected, order);
            expireOffers(order);
            makeDue(order);
        }
        api.awaitOffer(third, order);
    }

    @Test
    void theExpiryIsCheckedAfterWaitingForTheLock() throws Exception {
        TestActor rider = riderAt(1);
        UUID order = api.readyOrder(customer, restaurant);
        UUID offer = api.awaitOffer(rider, order);
        jdbc.sql("UPDATE offers SET expires_at = clock_timestamp() + interval '700 milliseconds' WHERE id = ?")
                .param(offer).update();
        CompletableFuture<Integer> accept = transaction.execute(tx -> {
            jdbc.sql("SELECT id FROM orders WHERE id = ? FOR UPDATE").param(order).query(UUID.class).single();
            var waiting = CompletableFuture.supplyAsync(() -> com.tomatolive.TestApi.statusOf(api.accept(rider, offer)));
            jdbc.sql("SELECT pg_sleep(1)::text").query(String.class).single();
            assertThat(waiting).isNotDone();
            return waiting;
        });
        assertThat(accept.get()).isEqualTo(409);
        assertThat(riderOf(order)).isNull();
    }

    @Test
    void aRiderNeverGetsMoreThanTheirCapacityAndAFreedSlotIsReused() {
        TestActor rider = riderAt(1);
        UUID one = api.readyOrder(customer, restaurant);
        UUID two = api.readyOrder(customer, restaurant);
        api.assign(rider, one);
        api.awaitOffer(rider, two);
        UUID three = api.readyOrder(customer, restaurant);
        dispatch.dispatch(three);
        assertThat(load(rider)).isEqualTo(2);
        assertThat(api.offersByOrder(rider)).containsOnlyKeys(two);

        api.setStatus(one, rider.token(), "PICKED_UP").expectStatus().isOk();
        api.setStatus(one, rider.token(), "DELIVERED").expectStatus().isOk();
        api.awaitOffer(rider, three);
    }

    @Test
    void cancellingWithdrawsTheOfferOrFreesTheRider() {
        TestActor rider = riderAt(1);
        UUID offered = api.readyOrder(customer, restaurant);
        UUID offer = api.awaitOffer(rider, offered);
        api.setStatus(offered, restaurant.token(), "CANCELLED").expectStatus().isOk();
        assertThat(load(rider)).isZero();
        api.accept(rider, offer).expectStatus().isEqualTo(409);

        UUID assigned = api.readyOrder(customer, restaurant);
        api.assign(rider, assigned);
        api.setStatus(assigned, restaurant.token(), "CANCELLED").expectStatus().isOk();
        assertThat(load(rider)).isZero();
        assertThat(offerStatuses(assigned)).containsExactly("RELEASED");
    }

    @Test
    void anOrderWaitsForARiderToComeOnlineInTheRadius() {
        TestActor away = riderAt(16);
        UUID order = api.readyOrder(customer, restaurant);
        dispatch.dispatch(order);
        assertThat(offerStatuses(order)).isEmpty();
        TestActor rider = riderAt(5);
        api.awaitOffer(rider, order);
        assertThat(api.offersByOrder(away)).isEmpty();
    }

    @Test
    void anOrderNobodyTakesIsCancelledAndRefundedAfterTenMinutes() {
        UUID order = api.readyOrder(customer, restaurant);
        waitedMinutes(order, 9);
        dispatch.dispatch(order);
        assertThat(statusAndRefund(order)).isEqualTo("READY false");
        waitedMinutes(order, 11);
        dispatch.dispatch(order);
        assertThat(statusAndRefund(order)).isEqualTo("CANCELLED true");
        api.get("/api/orders/" + order, customer.token()).expectBody()
                .jsonPath("$.cancel_reason").isEqualTo("No rider was available");
    }

    @Test
    void anOpenOfferIsHonouredBeforeGivingUp() {
        TestActor rider = riderAt(1);
        UUID accepted = api.readyOrder(customer, restaurant);
        UUID offer = api.awaitOffer(rider, accepted);
        waitedMinutes(accepted, 11);
        dispatch.dispatch(accepted);
        api.accept(rider, offer).expectStatus().isOk();

        UUID ignored = api.readyOrder(customer, restaurant);
        UUID late = api.awaitOffer(rider, ignored);
        waitedMinutes(ignored, 11);
        expireOffers(ignored);
        dispatch.dispatch(ignored);
        assertThat(statusAndRefund(ignored)).isEqualTo("CANCELLED true");
        api.accept(rider, late).expectStatus().isEqualTo(409);
        assertThat(load(rider)).isOne();
    }

    private void waitedMinutes(UUID order, int minutes) {
        jdbc.sql("UPDATE dispatch_queue SET queued_at = clock_timestamp() - make_interval(mins => ?) WHERE order_id = ?")
                .params(minutes, order).update();
    }

    private String statusAndRefund(UUID order) {
        return jdbc.sql("SELECT status || ' ' || refund_due FROM orders WHERE id = ?").param(order)
                .query(String.class).single();
    }

    @Test
    void onlyTheOfferedRiderMayAccept() {
        TestActor rider = riderAt(1);
        TestActor other = riderAt(2);
        UUID order = api.readyOrder(customer, restaurant);
        UUID offer = api.awaitOffer(rider, order);
        api.accept(other, offer).expectStatus().isForbidden();
        api.accept(rider, UUID.randomUUID()).expectStatus().isNotFound();
        String path = "/api/riders/" + rider.id() + "/offers";
        api.get(path, other.token()).expectStatus().isForbidden();
        api.get(path, null).expectStatus().isUnauthorized();
        api.post(path + "/" + offer + "/accept", customer.token(), "").expectStatus().isForbidden();
        assertThat(riderOf(order)).isNull();
    }

    @Test
    void workClaimedByACrashedWorkerIsPickedUpWhenTheLeaseEnds() {
        TestActor rider = riderAt(20);
        UUID order = api.readyOrder(customer, restaurant);
        dispatch.dispatch(order);
        makeDue(order);
        queue.claimDue(1000, Duration.ofSeconds(1));
        var kitchen = restaurantLocation();
        locations.record(rider.id(), kitchen.lat(), kitchen.lng(), null);
        api.awaitOffer(rider, order);
    }

    @Test
    void aSilentRiderLosesTheOrderBeforePickupButNotAfter() {
        TestActor silent = riderAt(1);
        UUID waiting = api.readyOrder(customer, restaurant);
        api.assign(silent, waiting);
        UUID carried = api.readyOrder(customer, restaurant);
        api.assign(silent, carried);
        api.setStatus(carried, silent.token(), "PICKED_UP").expectStatus().isOk();
        TestActor other = riderAt(2);

        silentRiders.reassignOrdersOfSilentRiders();
        assertThat(riderOf(waiting)).isEqualTo(silent.id());
        redis.opsForZSet().incrementScore("riders:seen", silent.id().toString(), -301_000);
        silentRiders.reassignOrdersOfSilentRiders();

        assertThat(load(silent)).isOne();
        assertThat(riderOf(carried)).isEqualTo(silent.id());
        api.assign(other, waiting);
        api.setStatus(waiting, silent.token(), "PICKED_UP").expectStatus().isForbidden();
        assertThat(offerStatuses(waiting)).containsExactly("RELEASED", "ACCEPTED");
    }

    @Test
    void losingRedisDataDoesNotTakeOrdersFromRiders() {
        TestActor rider = riderAt(1);
        UUID order = api.readyOrder(customer, restaurant);
        api.assign(rider, order);
        redis.opsForZSet().remove("riders:seen", rider.id().toString());
        silentRiders.reassignOrdersOfSilentRiders();
        assertThat(riderOf(order)).isEqualTo(rider.id());
    }
}
