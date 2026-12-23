package com.tomatolive.auth.controller;

import com.tomatolive.auth.dto.CreateUserRequest;
import com.tomatolive.auth.dto.CreateUserResponse;
import com.tomatolive.auth.model.User;
import com.tomatolive.auth.service.AuthService;
import com.tomatolive.common.ApiException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin")
@RestController
class AdminUserController {

    private static final int DEFAULT_CAPACITY = 2;

    private final AuthService auth;

    AdminUserController(AuthService auth) {
        this.auth = auth;
    }

    @Operation(summary = "Create a restaurant (needs location) or a rider (capacity defaults to 2)")
    @PostMapping("/api/admin/users")
    @ResponseStatus(HttpStatus.CREATED)
    CreateUserResponse create(@Valid @RequestBody CreateUserRequest request) {
        User user = switch (request.role()) {
            case RESTAURANT -> {
                if (request.location() == null) {
                    throw ApiException.invalidField("location", "is required for a restaurant");
                }
                yield auth.createRestaurant(request.name(), request.email(), request.password(), request.location());
            }
            case RIDER -> auth.createRider(request.name(), request.email(), request.password(),
                    request.capacity() == null ? DEFAULT_CAPACITY : request.capacity());
            case CUSTOMER, ADMIN -> throw ApiException.invalidField("role", "must be RESTAURANT or RIDER");
        };
        return new CreateUserResponse(user.getId(), user.getRole());
    }
}
