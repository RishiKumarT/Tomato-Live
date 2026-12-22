package com.tomatolive.auth;

import com.tomatolive.common.GeoPoint;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "restaurants")
public class Restaurant {

    @Id
    private UUID userId;

    private double lat;
    private double lng;

    protected Restaurant() {
    }

    Restaurant(UUID userId, GeoPoint location) {
        this.userId = userId;
        this.lat = location.lat();
        this.lng = location.lng();
    }
}
