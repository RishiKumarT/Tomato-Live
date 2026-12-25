package com.tomatolive.auth.model;

import com.tomatolive.common.ApiException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

public record Actor(UUID id, Role role) {

    public static final String ROLE_CLAIM = "role";

    public static Actor from(Jwt jwt) {
        return new Actor(UUID.fromString(jwt.getSubject()), Role.valueOf(jwt.getClaimAsString(ROLE_CLAIM)));
    }

    public void requireId(UUID owner) {
        if (!id.equals(owner)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "This id is not yours");
        }
    }
}
