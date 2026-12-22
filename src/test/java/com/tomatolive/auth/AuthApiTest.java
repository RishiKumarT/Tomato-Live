package com.tomatolive.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.tomatolive.IntegrationTest;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

@IntegrationTest
class AuthApiTest {

    @Autowired
    RestTestClient http;

    @Autowired
    JdbcClient jdbc;

    @Test
    void registersThenLogsInIgnoringEmailCase() {
        String email = uniqueEmail();
        post("/api/auth/register", null, register(email, "password-1")).expectStatus().isCreated()
                .expectBody().jsonPath("$.role").isEqualTo("CUSTOMER").jsonPath("$.token").isNotEmpty();

        post("/api/auth/login", null, login(email.toUpperCase(), "password-1")).expectStatus().isOk()
                .expectBody().jsonPath("$.token").isNotEmpty();
    }

    @Test
    void wrongPasswordAndUnknownEmailLookTheSame() {
        String email = uniqueEmail();
        post("/api/auth/register", null, register(email, "password-1")).expectStatus().isCreated();

        for (String body : new String[] {login(email, "wrong-password"), login(uniqueEmail(), "password-1")}) {
            post("/api/auth/login", null, body).expectStatus().isUnauthorized()
                    .expectBody().jsonPath("$.error.code").isEqualTo("BAD_CREDENTIALS");
        }
    }

    @Test
    void registrationCannotChooseARole() {
        String body = """
                {"name": "Eve", "email": "%s", "password": "password-1", "role": "ADMIN"}""".formatted(uniqueEmail());
        post("/api/auth/register", null, body).expectStatus().isCreated()
                .expectBody().jsonPath("$.role").isEqualTo("CUSTOMER");
    }

    @Test
    void simultaneousRegistrationsCreateOneUser() throws Exception {
        String email = uniqueEmail();
        Callable<Integer> attempt = () -> post("/api/auth/register", null, register(email, "password-1"))
                .returnResult(String.class).getStatus().value();
        try (var pool = Executors.newFixedThreadPool(8)) {
            var statuses = pool.invokeAll(IntStream.range(0, 8).mapToObj(i -> attempt).toList()).stream()
                    .map(future -> future.resultNow()).toList();
            assertThat(statuses).containsOnlyOnce(201).allMatch(s -> s == 201 || s == 409);
        }
        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE email = ?").param(email)
                .query(Integer.class).single()).isOne();
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void duplicateRegistrationDoesNotLogPersonalData(CapturedOutput output) {
        String email = uniqueEmail();
        post("/api/auth/register", null, register(email, "password-1")).expectStatus().isCreated();
        post("/api/auth/register", null, register(email, "password-1")).expectStatus().isEqualTo(409);
        assertThat(output.getAll()).doesNotContain(email).doesNotContain("$2a$");
    }

    @Test
    void validationErrorsNameTheField() {
        post("/api/auth/register", null, """
                {"name": "", "email": "not-an-email", "password": "short"}""")
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.error.code").isEqualTo("VALIDATION_FAILED")
                .jsonPath("$.error.request_id").isNotEmpty()
                .jsonPath("$.error.details[?(@.field == 'email')]").exists()
                .jsonPath("$.error.details[?(@.field == 'password')]").exists();
    }

    @Test
    void rejectsAPasswordBcryptWouldNotFullyHash() {
        post("/api/auth/register", null, register(uniqueEmail(), "€".repeat(40))).expectStatus().isBadRequest()
                .expectBody().jsonPath("$.error.details[0].field").isEqualTo("password");
    }

    @Test
    void adminCreatesARestaurantAndARider() {
        String admin = adminToken();
        post("/api/admin/users", admin, staff("RESTAURANT", "\"location\": {\"lat\": 17.4, \"lng\": 78.4}"))
                .expectStatus().isCreated();
        String id = post("/api/admin/users", admin, staff("RIDER", "\"capacity\": 3")).expectStatus().isCreated()
                .expectBody(Map.class).returnResult().getResponseBody().get("id").toString();

        assertThat(jdbc.sql("SELECT capacity FROM riders WHERE user_id = ?").param(UUID.fromString(id))
                .query(Integer.class).single()).isEqualTo(3);
    }

    @ParameterizedTest
    @CsvSource({"RESTAURANT, location", "ADMIN, role", "CUSTOMER, role"})
    void adminCannotCreateIncompleteOrOtherRoles(String role, String field) {
        post("/api/admin/users", adminToken(), staff(role, "\"capacity\": 1")).expectStatus().isBadRequest()
                .expectBody().jsonPath("$.error.details[0].field").isEqualTo(field);
    }

    @Test
    void protectedPathsNeedATokenAndTheRightRole() {
        post("/api/admin/users", null, "{}").expectStatus().isUnauthorized()
                .expectBody().jsonPath("$.error.code").isEqualTo("UNAUTHORIZED").jsonPath("$.error.request_id").isNotEmpty();

        String customer = post("/api/auth/register", null, register(uniqueEmail(), "password-1"))
                .expectBody(Map.class).returnResult().getResponseBody().get("token").toString();
        post("/api/admin/users", customer, "{}").expectStatus().isForbidden()
                .expectBody().jsonPath("$.error.code").isEqualTo("FORBIDDEN").jsonPath("$.error.request_id").isNotEmpty();
    }

    @Test
    void rejectsForgedExpiredAndUnsignedTokens() throws Exception {
        Instant future = Instant.now().plusSeconds(3600);
        Map<String, String> tokens = Map.of(
                "forged", signed("another-secret-another-secret-1234567", "tomato-live", future),
                "expired", signed(IntegrationTest.JWT_SECRET, "tomato-live", Instant.now().minusSeconds(3600)),
                "wrong issuer", signed(IntegrationTest.JWT_SECRET, "someone-else", future),
                "unsigned", new PlainJWT(claims("tomato-live", future)).serialize());
        tokens.forEach((name, token) -> assertThat(post("/api/admin/users", token, "{}")
                .returnResult(String.class).getStatus().value()).as(name).isEqualTo(401));

        post("/api/admin/users", signed(IntegrationTest.JWT_SECRET, "tomato-live", future), "{}")
                .expectStatus().isBadRequest();
    }

    private static String signed(String secret, String issuer, Instant expiry) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims(issuer, expiry));
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }

    private static JWTClaimsSet claims(String issuer, Instant expiry) {
        return new JWTClaimsSet.Builder().issuer(issuer).subject(UUID.randomUUID().toString())
                .claim("role", "ADMIN").expirationTime(Date.from(expiry)).build();
    }

    private String adminToken() {
        return post("/api/auth/login", null, login(IntegrationTest.ADMIN_EMAIL, IntegrationTest.ADMIN_PASSWORD))
                .expectStatus().isOk().expectBody(Map.class).returnResult().getResponseBody().get("token").toString();
    }

    private RestTestClient.ResponseSpec post(String path, String token, String body) {
        return http.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (token != null) {
                        headers.setBearerAuth(token);
                    }
                })
                .body(body).exchange();
    }

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@test.local";
    }

    private static String register(String email, String password) {
        return """
                {"name": "Asha", "email": "%s", "password": "%s"}""".formatted(email, password);
    }

    private static String login(String email, String password) {
        return """
                {"email": "%s", "password": "%s"}""".formatted(email, password);
    }

    private static String staff(String role, String extra) {
        return """
                {"role": "%s", "name": "Staff", "email": "%s", "password": "password-1", %s}"""
                .formatted(role, uniqueEmail(), extra);
    }
}
