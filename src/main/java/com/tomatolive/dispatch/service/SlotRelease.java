package com.tomatolive.dispatch.service;

import com.tomatolive.dispatch.repository.DispatchQueueRepository;
import com.tomatolive.dispatch.repository.RiderSlotRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class SlotRelease {

    private static final int ORDERS_TO_WAKE = 10;

    private final RiderSlotRepository slots;
    private final DispatchQueueRepository queue;

    SlotRelease(RiderSlotRepository slots, DispatchQueueRepository queue) {
        this.slots = slots;
        this.queue = queue;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void release(UUID rider) {
        slots.release(rider);
        queue.wakeOldestWaiting(ORDERS_TO_WAKE);
    }
}
