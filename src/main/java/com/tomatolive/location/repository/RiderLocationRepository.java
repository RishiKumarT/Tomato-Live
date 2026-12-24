package com.tomatolive.location.repository;

import com.tomatolive.common.GeoPoint;
import com.tomatolive.location.dto.NearbyRider;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

@Repository
public class RiderLocationRepository {

    private static final List<String> KEYS = List.of("riders:geo", "riders:seen", "riders:recorded");
    private static final double MAX_REDIS_LATITUDE = 85;

    private static final RedisScript<Long> RECORD_PING = script("record-ping", Long.class);
    private static final RedisScript<Long> FORGET_RIDERS = script("forget-riders", Long.class);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> NEAREST_RIDERS = script("nearest-riders", List.class);

    private final StringRedisTemplate redis;

    RiderLocationRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean record(UUID rider, double lat, double lng, Instant recordedAt) {
        String recorded = recordedAt == null ? "" : String.valueOf(recordedAt.toEpochMilli());
        return redis.execute(RECORD_PING, KEYS,
                rider.toString(), String.valueOf(lng), String.valueOf(lat), recorded) == 1;
    }

    @SuppressWarnings("unchecked")
    public List<NearbyRider> nearest(GeoPoint center, double radiusKm, Duration onlineWindow, int limit) {
        double lat = Math.clamp(center.lat(), -MAX_REDIS_LATITUDE, MAX_REDIS_LATITUDE);
        List<String> found = redis.execute(NEAREST_RIDERS, KEYS, center.lng().toString(), String.valueOf(lat),
                String.valueOf(radiusKm), String.valueOf(onlineWindow.toMillis()), String.valueOf(limit));
        return found.stream().map(line -> line.split(" "))
                .map(parts -> new NearbyRider(UUID.fromString(parts[0]), Double.parseDouble(parts[1])))
                .toList();
    }

    public long forgetSilentFor(Duration silence) {
        return redis.execute(FORGET_RIDERS, KEYS, String.valueOf(silence.toMillis()));
    }

    private static <T> RedisScript<T> script(String name, Class<T> resultType) {
        return RedisScript.of(new ClassPathResource("redis/" + name + ".lua"), resultType);
    }
}
