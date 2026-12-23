package com.tomatolive.auth.service;

import com.tomatolive.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AuthService auth;
    private final String email;
    private final String password;

    AdminBootstrap(AuthService auth, @Value("${app.admin.email}") String email,
            @Value("${app.admin.password}") String password) {
        this.auth = auth;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            log.warn("ADMIN_EMAIL or ADMIN_PASSWORD is not set, so no admin was created");
            return;
        }
        try {
            auth.createAdminIfMissing(email, password);
        } catch (ApiException ex) {
            log.info("Admin was not created: {}", ex.code());
        }
    }
}
