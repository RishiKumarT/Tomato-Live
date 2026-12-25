package com.tomatolive.location.dto;

import com.tomatolive.common.GeoPoint;
import java.time.Instant;
import java.util.UUID;

public record RiderPosition(UUID riderId, GeoPoint point, Instant seenAt) {

    public static RiderPosition parse(String line) {
        String[] parts = line.split(" ");
        return new RiderPosition(UUID.fromString(parts[0]),
                new GeoPoint(Double.valueOf(parts[2]), Double.valueOf(parts[1])),
                Instant.ofEpochMilli(Long.parseLong(parts[3])));
    }
}
