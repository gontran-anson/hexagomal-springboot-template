package com.dev.api.account;

import com.dev.api.FunctionalTest;
import com.dev.api.auth.TestAuthentication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Comptes, profils, rôles et contrôle d'accès, en HTTP sur l'application réelle (quel que soit le fournisseur). */
class AccessControlTest extends FunctionalTest {

    @Autowired
    private JdbcTemplate jdbc;

    private static String email() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    @Test
    void without_a_token_protected_paths_are_401_public_ones_open() throws Exception {
        anonymous();

        Reply reply = get("/accounts");
        assertThat(reply.status()).isEqualTo(401);
        assertThat(reply.raw().headers().firstValue("WWW-Authenticate")).hasValue("Bearer");
        assertThat(reply.body().get("detail").asString()).isEqualTo("authentication required");
        assertThat(get("/ping").status()).isEqualTo(200);
        assertThat(get("/v3/api-docs").status()).isEqualTo(200);
    }

    @Test
    void an_invalid_token_is_401() throws Exception {
        as("not-a-token");

        Reply reply = get("/me");
        assertThat(reply.status()).isEqualTo(401);
        assertThat(reply.raw().headers().firstValue("WWW-Authenticate").orElseThrow()).contains("invalid_token");
    }

    @Test
    void the_admin_sees_its_roles() throws Exception {
        Reply me = get("/me");

        assertThat(me.status()).as(me.raw().body()).isEqualTo(200);
        assertThat(me.body().get("email").asString()).isEqualTo(TestAuthentication.ADMIN_EMAIL);
        assertThat(me.body().get("roles").toString()).contains("account:write", "access:read");
    }

    @Test
    void a_user_without_the_role_is_403() throws Exception {
        as(TestAuthentication.userToken(this, email()));

        assertThat(get("/me").status()).isEqualTo(200);
        Reply reply = get("/accounts");
        assertThat(reply.status()).isEqualTo(403);
        assertThat(reply.body().get("status").asInt()).isEqualTo(403);
    }

    @Test
    void a_granted_role_works_at_the_next_request_and_a_revoked_one_too() throws Exception {
        String email = email();
        String userToken = TestAuthentication.userToken(this, email);
        String id = as(userToken).get("/me").body().get("id").asString();

        as(TestAuthentication.adminToken(this));
        Reply granted = send("PUT", "/accounts/" + id + "/access", """
                {"profiles": ["user"], "grantedRoles": ["account:read"], "revokedRoles": []}""");
        assertThat(granted.status()).as(granted.raw().body()).isEqualTo(200);
        assertThat(granted.body().get("roles").toString()).contains("account:read");

        assertThat(as(userToken).get("/accounts").status()).isEqualTo(200);

        as(TestAuthentication.adminToken(this));
        send("PUT", "/accounts/" + id + "/access", """
                {"profiles": ["user"], "grantedRoles": [], "revokedRoles": []}""");
        assertThat(as(userToken).get("/accounts").status()).isEqualTo(403);
    }

    @Test
    void a_profile_gives_its_roles_to_its_accounts() throws Exception {
        String code = "p" + UUID.randomUUID().toString().substring(0, 8);
        Reply created = send("POST", "/profiles", """
                {"code": "%s", "name": "Lecteur", "roles": ["account:read"]}""".formatted(code));
        assertThat(created.status()).as(created.raw().body()).isEqualTo(201);
        assertThat(send("POST", "/profiles", """
                {"code": "%s", "name": "x", "roles": []}""".formatted(code)).status()).isEqualTo(409);
        assertThat(send("POST", "/profiles", """
                {"code": "x%s", "name": "x", "roles": ["nope:read"]}""".formatted(code)).status()).isEqualTo(422);

        String userToken = TestAuthentication.userToken(this, email());
        String id = as(userToken).get("/me").body().get("id").asString();
        as(TestAuthentication.adminToken(this)).send("PUT", "/accounts/" + id + "/access", """
                {"profiles": ["%s"], "grantedRoles": [], "revokedRoles": []}""".formatted(code));
        assertThat(as(userToken).get("/accounts").status()).isEqualTo(200);

        as(TestAuthentication.adminToken(this));
        assertThat(send("DELETE", "/profiles/" + code, null).status()).isEqualTo(204);
        assertThat(as(userToken).get("/accounts").status()).isEqualTo(403);
    }

    @Test
    void a_write_records_its_author() throws Exception {
        String admin = get("/me").body().get("id").asString();
        String code = "p" + UUID.randomUUID().toString().substring(0, 8);
        send("POST", "/profiles", """
                {"code": "%s", "name": "Auteur", "roles": []}""".formatted(code));

        assertThat(jdbc.queryForMap("SELECT \"created_by\", \"updated_by\" FROM \"profiles\" WHERE \"code\" = ?", code))
                .containsEntry("created_by", admin).containsEntry("updated_by", admin);

        Reply updated = send("PUT", "/profiles/" + code, """
                {"name": "Auteurs", "roles": ["account:read"]}""");
        assertThat(updated.body().get("createdBy").asString()).isEqualTo(admin);
        assertThat(updated.body().get("updatedBy").asString()).isEqualTo(admin);
        assertThat(updated.body().get("createdAt").isNull()).isFalse();
        var journal = jdbc.query("SELECT \"action\", \"changes\", \"changed_by\" FROM \"change_log\""
                + " WHERE \"entity\" = 'profiles' AND \"entity_id\" = ? ORDER BY \"changed_at\", \"id\"",
                (rs, i) -> java.util.Arrays.asList(rs.getString(1), rs.getString(2), rs.getString(3)), code);
        assertThat(journal).extracting(row -> row.get(0)).containsExactly("CREATE", "UPDATE", "UPDATE");
        assertThat(journal).extracting(row -> row.get(1)).contains("{\"name\":[\"Auteur\",\"Auteurs\"]}",
                "{\"roles\":[[],[\"account:read\"]]}");
        assertThat(journal.get(1).get(2)).isEqualTo(admin);

        Reply changes = get("/changes?entity=profiles&entityId=" + code);
        assertThat(changes.status()).as(changes.raw().body()).isEqualTo(200);
        assertThat(changes.body().get("totalElements").asLong()).isEqualTo(3);
        assertThat(changes.body().get("items").get(2).get("action").asString()).isEqualTo("CREATE");   // le plus ancien en dernier
        assertThat(changes.body().toString()).contains("\"name\":[\"Auteur\",\"Auteurs\"]");
        assertThat(as(TestAuthentication.userToken(this, email())).get("/changes?entity=profiles").status()).isEqualTo(403);
    }

    @Test
    void a_profile_updated_from_a_stale_version_is_a_conflict() throws Exception {
        String code = "p" + UUID.randomUUID().toString().substring(0, 8);
        send("POST", "/profiles", """
                {"code": "%s", "name": "Lecteur", "roles": []}""".formatted(code));
        String etag = get("/profiles/" + code).raw().headers().firstValue("ETag").orElseThrow();

        assertThat(put("/profiles/" + code, etag, "{\"name\": \"Lecteurs\", \"roles\": []}").status()).isEqualTo(200);
        assertThat(put("/profiles/" + code, etag, "{\"name\": \"Autre\", \"roles\": []}").status()).isEqualTo(409);
    }

    private Reply put(String path, String ifMatch, String body) throws Exception {
        return send(request(path).header("Content-Type", "application/json").header("If-Match", ifMatch)
                .PUT(java.net.http.HttpRequest.BodyPublishers.ofString(body)));
    }

    @Test
    void account_lifecycle_and_rules() throws Exception {
        String email = email();
        Reply created = send("POST", "/accounts", """
                {"email": "%s", "displayName": "Bob", "profiles": ["user"]}""".formatted(email.toUpperCase()));
        assertThat(created.status()).as(created.raw().body()).isEqualTo(201);
        String id = created.body().get("id").asString();
        assertThat(created.body().get("email").asString()).isEqualTo(email);

        assertThat(send("POST", "/accounts", """
                {"email": "%s", "profiles": ["user"]}""".formatted(email)).status()).isEqualTo(409);
        assertThat(get("/accounts?size=100&q=" + email.substring(5, 20).toUpperCase()).body().get("items").get(0).get("id").asString())
                .isEqualTo(id);
        assertThat(send("POST", "/accounts", """
                {"email": "x%s", "profiles": ["nope"]}""".formatted(email)).status()).isEqualTo(422);

        Reply disabled = send("PUT", "/accounts/" + id, """
                {"displayName": "Bob", "status": "DISABLED"}""");
        assertThat(disabled.body().get("status").asString()).isEqualTo("DISABLED");
        assertThat(send("DELETE", "/accounts/" + id, null).status()).isEqualTo(204);
        assertThat(get("/accounts/" + id).status()).isEqualTo(404);
    }

    @Test
    void the_last_administrator_cannot_remove_itself() throws Exception {
        String id = get("/me").body().get("id").asString();

        Reply reply = send("PUT", "/accounts/" + id + "/access", """
                {"profiles": ["user"], "grantedRoles": [], "revokedRoles": []}""");
        assertThat(reply.status()).isEqualTo(422);
    }

    @Test
    void a_disabled_account_is_refused_at_once() throws Exception {
        String userToken = TestAuthentication.userToken(this, email());
        String id = as(userToken).get("/me").body().get("id").asString();

        as(TestAuthentication.adminToken(this)).send("PUT", "/accounts/" + id, """
                {"displayName": "x", "status": "DISABLED"}""");

        Reply reply = as(userToken).get("/me");
        assertThat(reply.status()).isIn(401, 403);
    }

    @Test
    void roles_are_listed_and_the_doc_shows_security() throws Exception {
        Reply roles = get("/roles");
        assertThat(roles.body().get("items").toString()).contains("account:read", "access:write");

        JsonNode spec = get("/v3/api-docs").body();
        assertThat(spec.at("/components/securitySchemes/bearer/scheme").asString()).isEqualTo("bearer");
        JsonNode listAccounts = spec.at("/paths/~1accounts/get");
        assertThat(listAccounts.at("/security/0").has("bearer")).isTrue();
        assertThat(listAccounts.get("responses").propertyNames()).contains("200", "401", "403");
        assertThat(listAccounts.get("description").asString()).contains("account:read");
        assertThat(spec.at("/paths/~1ping/get/security").isMissingNode()).as("public").isTrue();
    }
}
