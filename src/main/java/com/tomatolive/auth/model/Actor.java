package com.tomatolive.auth.model;

import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

public record Actor(UUID id, Role role) {

    public static final String ROLE_CLAIM = "role";

    public static Actor from(Jwt jwt) {
        return new Actor(UUID.fromString(jwt.getSubject()), Role.valueOf(jwt.getClaimAsString(ROLE_CLAIM)));
    }
}
