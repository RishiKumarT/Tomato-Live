package com.tomatolive.location.repository;

import com.tomatolive.common.GeoPoint;
import com.tomatolive.location.dto.NearbyRider;
import com.tomatolive.location.dto.RiderPosition;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

@Repository
public class RiderLocationRepository {

    public static final String PINGS_CHANNEL = "riders:pings";

    private static final List<String> KEYS = List.of("riders:geo", "riders:seen", "riders:recorded");
    private static final double MAX_REDIS_LATITUDE = 85;

    private static final RedisScript<Long> RECORD_PING = script("record-ping", Long.class);
    private static final RedisScript<Long> FORGET_RIDERS = script("forget-riders", Long.class);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> NEAREST_RIDERS = script("nearest-riders", List.class);
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> SILENT_RIDERS = script("silent-riders", List.class);

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> RIDER_POSITIONS = script("rider-positions", List.class);

    private final StringRedisTemplate redis;

    RiderLocationRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean record(UUID rider, double lat, double lng, Instant recordedAt) {
        String recorded = recordedAt == null ? "" : String.valueOf(recordedAt.toEpochMilli());
        return redis.execute(RECORD_PING, KEYS,
                rider.toString(), String.valueOf(lng), String.valueOf(lat), recorded,
                PINGS_CHANNEL) == 1;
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

    @SuppressWarnings("unchecked")
    public Set<UUID> silentFor(Duration silence, Set<UUID> riders) {
        Object[] arguments = Stream.concat(Stream.of(String.valueOf(silence.toMillis())),
                riders.stream().map(UUID::toString)).toArray();
        List<String> silent = redis.execute(SILENT_RIDERS, KEYS, arguments);
        return silent.stream().map(UUID::fromString).collect(Collectors.toSet());
    }

    @SuppressWarnings("unchecked")
    public Map<UUID, RiderPosition> positions(Set<UUID> riders) {
        List<String> found = redis.execute(RIDER_POSITIONS, KEYS, riders.stream().map(UUID::toString).toArray());
        return found.stream().map(RiderPosition::parse)
                .collect(Collectors.toMap(RiderPosition::riderId, position -> position));
    }

    public long forgetSilentFor(Duration silence) {
        return redis.execute(FORGET_RIDERS, KEYS, String.valueOf(silence.toMillis()));
    }

    private static <T> RedisScript<T> script(String name, Class<T> resultType) {
        return RedisScript.of(new ClassPathResource("redis/" + name + ".lua"), resultType);
    }
}
