package com.tomatolive.ratelimit.repository;

import com.tomatolive.ratelimit.config.RateLimitProperties.Limit;
import java.time.Duration;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

@Repository
public class TokenBucketRepository {

    private static final RedisScript<Long> TAKE_TOKEN =
            RedisScript.of(new ClassPathResource("redis/take-token.lua"), Long.class);

    private final StringRedisTemplate redis;

    TokenBucketRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public Duration take(String key, Limit limit) {
        return Duration.ofMillis(redis.execute(TAKE_TOKEN, List.of("limit:" + key),
                String.valueOf(limit.burst()), String.valueOf(limit.perMinute())));
    }
}
