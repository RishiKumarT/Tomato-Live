package com.tomatolive;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.jwt.secret=" + IntegrationTest.JWT_SECRET,
        "app.payment.webhook-secret=" + IntegrationTest.WEBHOOK_SECRET,
        "app.eval.enabled=true",
        "app.admin.email=" + IntegrationTest.ADMIN_EMAIL,
        "app.admin.password=" + IntegrationTest.ADMIN_PASSWORD,
        "logging.structured.format.console="
})
@AutoConfigureRestTestClient
@Import(Containers.class)
public @interface IntegrationTest {

    String JWT_SECRET = "test-only-secret-test-only-secret-1234";
    String WEBHOOK_SECRET = "test-only-webhook-secret";
    String ADMIN_EMAIL = "admin@test.local";
    String ADMIN_PASSWORD = "test-only-admin-password";
}
