package com.tomatolive.auth.dto;

import com.tomatolive.common.GeoPoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.Objects;

public record ActorsRequest(
        @Min(0) @Max(1000) Integer riders,
        @Min(0) @Max(1000) Integer restaurants,
        @Min(0) @Max(1000) Integer customers,
        @NotNull @Valid GeoPoint near,
        @Min(1) @Max(10) Integer riderCapacity) {

    private static final int DEFAULT_CAPACITY = 2;

    public ActorsRequest {
        riders = Objects.requireNonNullElse(riders, 0);
        restaurants = Objects.requireNonNullElse(restaurants, 0);
        customers = Objects.requireNonNullElse(customers, 0);
        riderCapacity = Objects.requireNonNullElse(riderCapacity, DEFAULT_CAPACITY);
    }
}
