package com.tomatolive.ratelimit.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tomatolive.ratelimit.config.RateLimitProperties;
import com.tomatolive.ratelimit.config.RateLimitProperties.Limit;
import com.tomatolive.ratelimit.repository.TokenBucketRepository;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;

class RateLimiterTest {

    private static final Limit LIMIT = new Limit(1, 1);

    private final TokenBucketRepository buckets = mock(TokenBucketRepository.class);

    @Test
    void requestsPassWithoutWaitingForRedisWhileItIsDown() {
        RateLimiter limiter = limiter(Duration.ofMinutes(1));
        when(buckets.take(any(), any())).thenThrow(new RedisConnectionFailureException("down"));
        assertThat(limiter.waitFor("a", LIMIT)).isZero();
        assertThat(limiter.waitFor("a", LIMIT)).isZero();
        verify(buckets, times(1)).take(any(), any());
    }

    @Test
    void limitsReturnWhenRedisIsBack() {
        RateLimiter limiter = limiter(Duration.ZERO);
        when(buckets.take(any(), any())).thenThrow(new RedisConnectionFailureException("down"))
                .thenReturn(Duration.ofSeconds(3));
        assertThat(limiter.waitFor("a", LIMIT)).isZero();
        assertThat(limiter.waitFor("a", LIMIT)).isEqualTo(Duration.ofSeconds(3));
    }

    private RateLimiter limiter(Duration pause) {
        return new RateLimiter(buckets, new RateLimitProperties(pause, LIMIT, LIMIT, LIMIT));
    }
}
