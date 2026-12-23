package com.tomatolive.auth.controller;

import com.tomatolive.auth.dto.LoginRequest;
import com.tomatolive.auth.dto.RegisterRequest;
import com.tomatolive.auth.dto.SessionResponse;
import com.tomatolive.auth.model.User;
import com.tomatolive.auth.service.AuthService;
import com.tomatolive.auth.service.TokenService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth")
@RestController
@RequestMapping("/api/auth")
@SecurityRequirements
class AuthController {

    private final AuthService auth;
    private final TokenService tokens;

    AuthController(AuthService auth, TokenService tokens) {
        this.auth = auth;
        this.tokens = tokens;
    }

    @Operation(summary = "Register a customer")
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    SessionResponse register(@Valid @RequestBody RegisterRequest request) {
        return session(auth.registerCustomer(request.name(), request.email(), request.password()));
    }

    @Operation(summary = "Log in with any role")
    @PostMapping("/login")
    SessionResponse login(@Valid @RequestBody LoginRequest request) {
        return session(auth.login(request.email(), request.password()));
    }

    private SessionResponse session(User user) {
        return new SessionResponse(user.getId(), user.getRole(), tokens.issue(user));
    }
}
