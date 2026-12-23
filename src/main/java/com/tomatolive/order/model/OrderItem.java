package com.tomatolive.order.model;

import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

@Embeddable
public record OrderItem(String name, int quantity, BigDecimal price) {

    BigDecimal subtotal() {
        return price.multiply(BigDecimal.valueOf(quantity));
    }
}
