package com.tomatolive.order.repository;

import com.tomatolive.order.model.Order;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    Optional<Order> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = ?1")
    Optional<Order> findForUpdate(UUID id);

    @Query(nativeQuery = true, value = """
            SELECT * FROM orders
            WHERE status = 'PLACED' AND created_at < ?1
            ORDER BY created_at LIMIT ?2
            FOR UPDATE SKIP LOCKED""")
    List<Order> lockUnpaidBefore(Instant cutoff, int limit);

    interface Assignment {

        UUID getId();

        UUID getRiderId();
    }

    @Query("select o.id as id, o.riderId as riderId from Order o where o.status = READY and o.riderId is not null")
    List<Assignment> findAssignedBeforePickup();

    @Query(nativeQuery = true, value = """
            SELECT EXISTS (SELECT 1 FROM offers WHERE order_id = ?1 AND rider_id = ?2 AND status = 'PENDING')""")
    boolean isOfferedTo(UUID id, UUID rider);
}
