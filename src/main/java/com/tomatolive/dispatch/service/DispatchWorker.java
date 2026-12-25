package com.tomatolive.dispatch.service;

import com.tomatolive.dispatch.config.DispatchProperties;
import com.tomatolive.dispatch.repository.DispatchQueueRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class DispatchWorker {

    private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);
    private static final int BATCH_SIZE = 20;

    private final DispatchQueueRepository queue;
    private final DispatchService dispatch;
    private final DispatchProperties properties;

    DispatchWorker(DispatchQueueRepository queue, DispatchService dispatch, DispatchProperties properties) {
        this.queue = queue;
        this.dispatch = dispatch;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.dispatch.poll-interval}")
    void run() {
        List<UUID> claimed;
        do {
            claimed = queue.claimDue(BATCH_SIZE, properties.lease());
            for (UUID orderId : claimed) {
                try {
                    dispatch.dispatch(orderId);
                } catch (RedisConnectionFailureException | QueryTimeoutException ex) {
                    log.warn("Redis is unavailable, dispatch continues when it is back: {}", ex.getMessage());
                    return;
                } catch (RuntimeException ex) {
                    log.error("Dispatch of order {} failed and will be retried", orderId, ex);
                }
            }
        } while (!claimed.isEmpty());
    }
}
