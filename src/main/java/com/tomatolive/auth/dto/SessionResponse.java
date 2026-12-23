package com.tomatolive.auth.dto;

import com.tomatolive.auth.model.Role;
import java.util.UUID;

public record SessionResponse(UUID id, Role role, String token) {
}
