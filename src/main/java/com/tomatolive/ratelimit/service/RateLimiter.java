package com.tomatolive.ratelimit.service;

import com.tomatolive.ratelimit.config.RateLimitProperties;
import com.tomatolive.ratelimit.config.RateLimitProperties.Limit;
import com.tomatolive.ratelimit.repository.TokenBucketRepository;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    private final TokenBucketRepository buckets;
    private final long pauseNanos;
    private volatile long failedAt;
    private volatile boolean paused;

    RateLimiter(TokenBucketRepository buckets, RateLimitProperties properties) {
        this.buckets = buckets;
        this.pauseNanos = properties.pauseAfterFailure().toNanos();
    }

    public Duration waitFor(String key, Limit limit) {
        if (paused && System.nanoTime() - failedAt < pauseNanos) {
            return Duration.ZERO;
        }
        try {
            Duration wait = buckets.take(key, limit);
            paused = false;
            return wait;
        } catch (DataAccessException ex) {
            failedAt = System.nanoTime();
            paused = true;
            log.warn("Rate limits are off while Redis is unavailable: {}", ex.getMessage());
            return Duration.ZERO;
        }
    }
}
