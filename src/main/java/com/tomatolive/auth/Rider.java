package com.tomatolive.auth;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "riders")
public class Rider {

    @Id
    private UUID userId;

    private int capacity;

    protected Rider() {
    }

    Rider(UUID userId, int capacity) {
        this.userId = userId;
        this.capacity = capacity;
    }
}
