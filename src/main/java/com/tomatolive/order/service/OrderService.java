package com.tomatolive.order.service;

import com.tomatolive.auth.model.Actor;
import com.tomatolive.auth.model.Role;
import com.tomatolive.auth.repository.RestaurantRepository;
import com.tomatolive.common.ApiException;
import com.tomatolive.order.dto.CreateOrderRequest;
import com.tomatolive.order.dto.OrderResponse;
import com.tomatolive.order.model.Order;
import com.tomatolive.order.model.OrderEvent;
import com.tomatolive.order.model.OrderItem;
import com.tomatolive.order.repository.OrderEventRepository;
import com.tomatolive.order.repository.OrderRepository;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final OrderEventRepository events;
    private final RestaurantRepository restaurants;
    private final TransactionTemplate transaction;
    private final JsonMapper json;

    OrderService(OrderRepository orders, OrderEventRepository events, RestaurantRepository restaurants,
            TransactionTemplate transaction, JsonMapper json) {
        this.orders = orders;
        this.events = events;
        this.restaurants = restaurants;
        this.transaction = transaction;
        this.json = json;
    }

    public record Creation(OrderResponse order, boolean replayed) {
    }

    public Creation create(Actor customer, String idempotencyKey, CreateOrderRequest request) {
        String hash = hash(request);
        Optional<Creation> replay = findReplay(customer, idempotencyKey, hash);
        if (replay.isPresent()) {
            return replay.get();
        }
        try {
            return new Creation(insert(customer, idempotencyKey, hash, request), false);
        } catch (DataIntegrityViolationException lostRace) {
            return findReplay(customer, idempotencyKey, hash).orElseThrow(() -> lostRace);
        }
    }

    public OrderResponse get(Actor actor, UUID id) {
        return transaction.execute(tx -> {
            Optional<Order> order = orders.findById(id);
            if (order.isPresent() && actor.role() == Role.RIDER && orders.isOfferedTo(id, actor.id())) {
                return OrderResponse.of(order.get());
            }
            return OrderResponse.of(requireVisible(order, actor));
        });
    }

    static Order requireVisible(Optional<Order> found, Actor actor) {
        Order order = found.orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        if (!order.involves(actor)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "This order is not yours");
        }
        return order;
    }

    private Optional<Creation> findReplay(Actor customer, String idempotencyKey, String hash) {
        return transaction.execute(tx -> orders.findByCustomerIdAndIdempotencyKey(customer.id(), idempotencyKey)
                .map(order -> {
                    if (!order.getRequestHash().equals(hash)) {
                        throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED",
                                "This Idempotency-Key was already used with a different body");
                    }
                    return new Creation(OrderResponse.of(order), true);
                }));
    }

    private OrderResponse insert(Actor customer, String idempotencyKey, String hash, CreateOrderRequest request) {
        List<OrderItem> items = request.items().stream()
                .map(item -> new OrderItem(item.name(), item.quantity(), item.price()))
                .toList();
        return transaction.execute(tx -> {
            if (!restaurants.existsById(request.restaurantId())) {
                throw ApiException.invalidField("restaurant_id", "does not exist");
            }
            Order order = orders.saveAndFlush(new Order(customer.id(), request.restaurantId(),
                    request.deliveryLocation(), items, idempotencyKey, hash));
            events.save(new OrderEvent(order, customer));
            return OrderResponse.of(order);
        });
    }

    private String hash(CreateOrderRequest request) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(request));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
