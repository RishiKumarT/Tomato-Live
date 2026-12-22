package com.tomatolive.auth;

import com.tomatolive.common.ApiException;
import com.tomatolive.common.GeoPoint;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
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

    record CreateUserRequest(
            @NotNull Role role,
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @Valid GeoPoint location,
            @Min(1) @Max(10) Integer capacity) {
    }

    record CreateUserResponse(UUID id, Role role) {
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
