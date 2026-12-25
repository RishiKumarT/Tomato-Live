package com.tomatolive.dispatch.service;

import com.tomatolive.dispatch.config.DispatchProperties;
import com.tomatolive.dispatch.repository.DispatchQueueRepository;
import com.tomatolive.dispatch.repository.RiderSlotRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class SlotRelease {

    private static final int ORDERS_TO_WAKE = 3;

    private final RiderSlotRepository slots;
    private final DispatchQueueRepository queue;
    private final DispatchProperties properties;

    SlotRelease(RiderSlotRepository slots, DispatchQueueRepository queue, DispatchProperties properties) {
        this.slots = slots;
        this.queue = queue;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void release(UUID orderId, UUID rider) {
        slots.release(rider);
        queue.wakeOldestWaitingNear(orderId, properties.radiusKm(), ORDERS_TO_WAKE);
    }
}
