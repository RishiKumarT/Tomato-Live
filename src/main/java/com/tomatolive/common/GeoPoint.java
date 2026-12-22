package com.tomatolive.common;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.util.concurrent.ThreadLocalRandom;

public record GeoPoint(
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {

    private static final double KM_PER_DEGREE_LAT = 111.32;

    public GeoPoint randomPointWithin(double radiusKm) {
        var random = ThreadLocalRandom.current();
        double distance = radiusKm * Math.sqrt(random.nextDouble());
        double angle = random.nextDouble(2 * Math.PI);
        double dLat = distance * Math.cos(angle) / KM_PER_DEGREE_LAT;
        double dLng = distance * Math.sin(angle) / (KM_PER_DEGREE_LAT * Math.max(0.01, Math.cos(Math.toRadians(lat))));
        return new GeoPoint(Math.clamp(lat + dLat, -90, 90), Math.clamp(lng + dLng, -180, 180));
    }
}
