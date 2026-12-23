package com.tomatolive.order.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.tomatolive.common.GeoPoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CreateOrderRequest(
        @NotNull UUID restaurantId,
        @NotEmpty @Size(max = 50) List<@NotNull @Valid Item> items,
        @NotNull @Valid @JsonAlias({"drop", "dropoff"}) GeoPoint deliveryLocation) {

    public record Item(
            @NotBlank @Size(max = 100) String name,
            @NotNull @Min(1) @Max(100) @JsonAlias("qty") Integer quantity,
            @NotNull @DecimalMin("0.01") @Digits(integer = 6, fraction = 2) @JsonAlias("unit_price") BigDecimal price) {

        public Item {
            if (price != null && price.scale() < 2) {
                price = price.setScale(2);
            }
        }
    }
}
