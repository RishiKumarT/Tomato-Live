package com.tomatolive.auth.model;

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

    public Rider(UUID userId, int capacity) {
        this.userId = userId;
        this.capacity = capacity;
    }
}
