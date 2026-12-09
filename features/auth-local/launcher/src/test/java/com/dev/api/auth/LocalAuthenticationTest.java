package com.dev.api.auth;

import com.dev.api.FunctionalTest;
import com.dev.api.auth.adapter.RfcTotp;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

import static com.dev.api.auth.TestAuthentication.PASSWORD;
import static com.dev.api.auth.TestAuthentication.jsonPost;
import static com.dev.api.auth.TestAuthentication.linkToken;
import static org.assertj.core.api.Assertions.assertThat;

/** Authentification locale de bout en bout, en HTTP : inscription, e-mails, sessions, double authentification. */
class LocalAuthenticationTest extends FunctionalTest {

    private static String email() {
        return "local-" + UUID.randomUUID() + "@example.com";
    }

    private Reply post(String path, String body) throws Exception {
        return send(jsonPost(this, path, body));
    }

    private String registeredAndVerified(String email) throws Exception {
        assertThat(post("/auth/register", """
                {"email": "%s", "password": "%s", "displayName": "Alice"}""".formatted(email, PASSWORD)).status()).isEqualTo(202);
        assertThat(post("/auth/verify-email", """
                {"token": "%s"}""".formatted(linkToken(this, email))).status()).isEqualTo(204);
        return email;
    }

    private Reply login(String email, String password) throws Exception {
        return post("/auth/login", """
                {"email": "%s", "password": "%s"}""".formatted(email, password));
    }

    @Test
    void register_confirm_login_refresh_logout() throws Exception {
        String email = email();
        post("/auth/register", """
                {"email": "%s", "password": "%s"}""".formatted(email, PASSWORD));
        assertThat(login(email, PASSWORD).status()).as("email not verified").isEqualTo(403);
        assertThat(post("/auth/verify-email", """
                {"token": "%s"}""".formatted(linkToken(this, email))).status()).isEqualTo(204);

        Reply session = login(email, PASSWORD);
        assertThat(session.status()).as(session.raw().body()).isEqualTo(200);
        assertThat(session.raw().headers().firstValue("Cache-Control")).hasValue("no-store");
        String access = session.body().get("accessToken").asString();
        String refresh = session.body().get("refreshToken").asString();
        assertThat(as(access).get("/me").body().get("email").asString()).isEqualTo(email);

        Reply renewed = post("/auth/refresh", """
                {"refreshToken": "%s"}""".formatted(refresh));
        assertThat(renewed.status()).isEqualTo(200);
        String newAccess = renewed.body().get("accessToken").asString();
        assertThat(post("/auth/refresh", """
                {"refreshToken": "%s"}""".formatted(refresh)).status()).as("single use").isEqualTo(401);
        assertThat(as(newAccess).get("/me").status()).as("reuse closed the whole session").isEqualTo(401);

        String again = login(email, PASSWORD).body().get("accessToken").asString();
        assertThat(as(again).send("POST", "/auth/logout", null).status()).isEqualTo(204);
        assertThat(as(again).get("/me").status()).isEqualTo(401);
    }

    @Test
    void wrong_password_and_unknown_email_look_the_same() throws Exception {
        String email = registeredAndVerified(email());

        Reply wrong = login(email, "wrong password!!");
        Reply unknown = login(email(), PASSWORD);
        assertThat(wrong.status()).isEqualTo(401);
        assertThat(unknown.status()).isEqualTo(401);
        assertThat(wrong.body().get("detail")).isEqualTo(unknown.body().get("detail"));
    }

    @Test
    void forgotten_password() throws Exception {
        String email = registeredAndVerified(email());
        String oldAccess = login(email, PASSWORD).body().get("accessToken").asString();

        assertThat(post("/auth/forgot-password", """
                {"email": "%s"}""".formatted(email)).status()).isEqualTo(202);
        assertThat(post("/auth/forgot-password", """
                {"email": "%s"}""".formatted(email())).status()).as("same answer").isEqualTo(202);
        assertThat(post("/auth/reset-password", """
                {"token": "%s", "password": "a brand new password"}""".formatted(linkToken(this, email))).status()).isEqualTo(204);

        assertThat(as(oldAccess).get("/me").status()).as("sessions closed").isEqualTo(401);
        assertThat(login(email, "a brand new password").status()).isEqualTo(200);
    }

    @Test
    void sessions_list_and_revocation() throws Exception {
        String email = registeredAndVerified(email());
        String phone = login(email, PASSWORD).body().get("accessToken").asString();
        String laptop = login(email, PASSWORD).body().get("accessToken").asString();

        JsonNode sessions = as(laptop).get("/me/sessions").body();
        assertThat(sessions.size()).isEqualTo(2);
        String phoneId = null;
        for (JsonNode s : sessions) if (!s.get("current").asBoolean()) phoneId = s.get("id").asString();

        assertThat(as(laptop).send("DELETE", "/me/sessions/" + phoneId, null).status()).isEqualTo(204);
        assertThat(as(phone).get("/me").status()).isEqualTo(401);
        assertThat(as(laptop).get("/me").status()).isEqualTo(200);
    }

    @Test
    void change_password_keeps_this_session_only() throws Exception {
        String email = registeredAndVerified(email());
        String other = login(email, PASSWORD).body().get("accessToken").asString();
        String current = login(email, PASSWORD).body().get("accessToken").asString();

        assertThat(as(current).send("PUT", "/me/password", """
                {"currentPassword": "wrong password!!", "newPassword": "another long password"}""").status()).isEqualTo(422);
        assertThat(as(current).send("PUT", "/me/password", """
                {"currentPassword": "%s", "newPassword": "another long password"}""".formatted(PASSWORD)).status()).isEqualTo(204);

        assertThat(as(other).get("/me").status()).isEqualTo(401);
        assertThat(as(current).get("/me").status()).isEqualTo(200);
    }

    @Test
    void two_factor_authentication() throws Exception {
        String email = registeredAndVerified(email());
        String access = login(email, PASSWORD).body().get("accessToken").asString();

        Reply setup = as(access).send("POST", "/me/totp", null);
        assertThat(setup.status()).as(setup.raw().body()).isEqualTo(200);
        byte[] key = RfcTotp.fromBase32(setup.body().get("secret").asString());
        long step = Instant.now().getEpochSecond() / 30;
        Reply confirmed = as(access).send("POST", "/me/totp/confirm", """
                {"code": "%s"}""".formatted(RfcTotp.code(key, step)));
        assertThat(confirmed.status()).as(confirmed.raw().body()).isEqualTo(200);
        String recovery = confirmed.body().get("codes").get(0).asString();

        Reply missing = login(email, PASSWORD);
        assertThat(missing.status()).isEqualTo(401);
        assertThat(missing.body().get("detail").asString()).isEqualTo("totp code required");
        assertThat(post("/auth/login", """
                {"email": "%s", "password": "%s", "totpCode": "%s"}""".formatted(email, PASSWORD, RfcTotp.code(key, step + 1)))
                .status()).isEqualTo(200);
        assertThat(post("/auth/login", """
                {"email": "%s", "password": "%s", "totpCode": "%s"}""".formatted(email, PASSWORD, recovery)).status()).isEqualTo(200);
    }

    @Test
    void an_account_created_by_the_admin_is_invited_by_email() throws Exception {
        String email = email();
        assertThat(send("POST", "/accounts", """
                {"email": "%s", "profiles": ["user"]}""".formatted(email)).status()).isEqualTo(201);

        assertThat(post("/auth/reset-password", """
                {"token": "%s", "password": "%s"}""".formatted(linkToken(this, email), PASSWORD)).status()).isEqualTo(204);
        assertThat(login(email, PASSWORD).status()).isEqualTo(200);
    }

    @Test
    void auth_endpoints_are_documented() throws Exception {
        JsonNode spec = get("/v3/api-docs").body();

        assertThat(spec.at("/paths/~1auth~1login/post/responses").propertyNames()).contains("200", "401", "403", "429");
        assertThat(spec.at("/paths/~1auth~1login/post/security").isMissingNode()).as("public").isTrue();
        assertThat(spec.at("/paths/~1auth~1logout/post/responses").propertyNames()).contains("204", "401");
    }
}
