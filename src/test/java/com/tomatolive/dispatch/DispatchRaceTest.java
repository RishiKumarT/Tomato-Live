package com.tomatolive.dispatch;

import static com.tomatolive.TestApi.statusOf;
import static org.assertj.core.api.Assertions.assertThat;

import com.tomatolive.TestApi.TestActor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

class DispatchRaceTest extends DispatchTestBase {

    private static final int ROUNDS = 20;

    @Test
    void eightWorkersOnOneOrderMakeOneOffer() throws Exception {
        List<TestActor> riders = IntStream.rangeClosed(1, 5).mapToObj(this::riderAt).toList();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int round = 0; round < ROUNDS; round++) {
                UUID order = api.readyOrder(customer, restaurant);
                together(pool, Collections.nCopies(8, dispatching(order)));
                assertThat(offerStatuses(order)).as("round %d", round).containsExactly("PENDING");
                assertThat(riders.stream().mapToInt(this::load).sum()).isOne();
                api.setStatus(order, restaurant.token(), "CANCELLED").expectStatus().isOk();
            }
        }
    }

    @RepeatedTest(5)
    void manyOrdersAndFewSlotsNeverExceedCapacity() throws Exception {
        List<TestActor> riders = IntStream.rangeClosed(1, 5).mapToObj(this::riderAt).toList();
        List<UUID> orders = IntStream.range(0, 30).mapToObj(i -> api.readyOrder(customer, restaurant)).toList();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 3; i++) {
                together(pool, orders.stream().map(this::dispatching).toList());
            }
        }
        assertThat(riders).allSatisfy(rider -> assertThat(load(rider)).isEqualTo(2));
        assertThat(orders.stream().mapToInt(order -> offerStatuses(order).size()).sum()).isEqualTo(10);
    }

    @Test
    void acceptExpiryAndCancellationAtOnceLeaveOneOutcome() throws Exception {
        TestActor first = riderAt(1);
        TestActor second = riderAt(2);
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int round = 0; round < ROUNDS; round++) {
                UUID order = api.readyOrder(customer, restaurant);
                UUID offer = api.awaitOffer(first, order);
                boolean cancel = round % 2 == 0;
                List<Callable<Integer>> calls = new ArrayList<>(Collections.nCopies(4,
                        () -> statusOf(api.accept(first, offer))));
                calls.add(() -> {
                    expireOffers(order);
                    dispatch.dispatch(order);
                    return 0;
                });
                if (cancel) {
                    calls.add(() -> statusOf(api.setStatus(order, restaurant.token(), "CANCELLED")));
                }
                Collections.shuffle(calls);
                List<Integer> results = together(pool, calls);
                assertThat(results).as("round %d", round).allMatch(s -> s == 0 || s == 200 || s == 409);
                boolean accepted = offerStatuses(order).contains("ACCEPTED");
                if (!cancel) {
                    assertThat(results.contains(200)).isEqualTo(accepted);
                    assertThat(riderOf(order)).isEqualTo(accepted ? first.id() : null);
                }
                noOrderHasTwoRidersAndNoRiderIsOverCapacity();
                if (!cancel) {
                    api.setStatus(order, restaurant.token(), "CANCELLED").expectStatus().isOk();
                }
                assertThat(load(first) + load(second)).isZero();
            }
        }
    }

    @Test
    void sixtyOrdersAndFifteenBusyRidersAllGetDeliveredOnce() throws Exception {
        List<TestActor> riders = IntStream.rangeClosed(1, 15).mapToObj(i -> riderAt(i * 0.3)).toList();
        Map<UUID, UUID> winners = new ConcurrentHashMap<>();
        Queue<String> problems = new ConcurrentLinkedQueue<>();
        Set<UUID> delivered = ConcurrentHashMap.newKeySet();
        List<UUID> orders = Collections.synchronizedList(new ArrayList<>());
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (TestActor rider : riders) {
                pool.submit(() -> {
                    while (delivered.size() < 60 && problems.isEmpty() && !Thread.currentThread().isInterrupted()) {
                        api.offersByOrder(rider).forEach((order, offer) -> {
                            try {
                                List<Integer> accepts = List.of(statusOf(api.accept(rider, offer)),
                                        statusOf(api.accept(rider, offer)));
                                if (!accepts.equals(List.of(200, 200))) {
                                    problems.add("accept " + accepts);
                                }
                                UUID previous = winners.put(order, rider.id());
                                if (previous != null) {
                                    problems.add("order " + order + " accepted twice");
                                }
                                int picked = statusOf(api.setStatus(order, rider.token(), "PICKED_UP"));
                                int done = statusOf(api.setStatus(order, rider.token(), "DELIVERED"));
                                if (picked != 200 || done != 200) {
                                    problems.add("pickup " + picked + ", delivery " + done);
                                }
                                delivered.add(order);
                            } catch (RuntimeException | AssertionError ex) {
                                problems.add(ex.toString());
                            }
                        });
                        Thread.sleep(20);
                    }
                    return null;
                });
            }
            for (int i = 0; i < 6; i++) {
                pool.submit(() -> IntStream.range(0, 10).forEach(n -> orders.add(api.readyOrder(customer, restaurant))));
            }
            for (int i = 0; i < 3; i++) {
                pool.submit(() -> {
                    while (delivered.size() < 60 && problems.isEmpty()) {
                        List.copyOf(orders).forEach(dispatch::dispatch);
                    }
                });
            }
            try {
                await("all orders delivered", () -> delivered.size() == 60 || !problems.isEmpty());
            } finally {
                pool.shutdownNow();
            }
        }
        assertThat(problems).isEmpty();
        assertThat(riders).allSatisfy(rider -> assertThat(load(rider)).isZero());
    }

    private Callable<Object> dispatching(UUID order) {
        return () -> {
            dispatch.dispatch(order);
            return order;
        };
    }
}
