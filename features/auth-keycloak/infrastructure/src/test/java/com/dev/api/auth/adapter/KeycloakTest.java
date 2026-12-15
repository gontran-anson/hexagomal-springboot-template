package com.dev.api.auth.adapter;

import com.dev.api.account.model.Account;
import com.dev.api.auth.model.VerifiedToken;
import com.dev.api.common.adapter.cache.TieredCache;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Contre un vrai Keycloak (Docker), avec le realm de développement (keycloak/realm-dev.json). */
@Testcontainers(disabledWithoutDocker = true)
class KeycloakTest {

    @Container
    static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("quay.io/keycloak/keycloak:26.4")
            .withExposedPorts(8080)
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of("../keycloak/realm-dev.json")), "/opt/keycloak/data/import/realm-dev.json")
            .withCommand("start-dev", "--import-realm")
            .waitingFor(Wait.forHttp("/realms/app").forPort(8080)
                    .withStartupTimeout(Duration.ofMinutes(6)));   // lent quand Docker est chargé (vérification complète)

    private final RestClient http = RestClient.create();

    private KeycloakSettings settings(boolean introspect) {
        String url = "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080);
        return new KeycloakSettings(url, "app", "api", "api-secret-change-me", "api", introspect, Duration.ofMinutes(5));
    }

    private KeycloakTokenVerifier verifier() {
        return new KeycloakTokenVerifier(settings(true), http, new TieredCache("test", JsonMapper.builder().build(),
                Clock.systemUTC(), 100, null), Clock.systemUTC());
    }

    /** Connexion de l'administrateur du realm de dev par le client « web » (mot de passe : dev seulement). */
    private String login(String username, String password) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "password");
        form.add("client_id", "web");
        form.add("username", username);
        form.add("password", password);
        Map<?, ?> body = http.post().uri(settings(true).issuer() + "/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(Map.class);
        return String.valueOf(body.get("access_token"));
    }

    @Test
    void a_keycloak_token_is_verified_and_describes_its_user() {
        String token = login("admin@example.com", "admin");

        Optional<VerifiedToken> verified = verifier().verify(token);

        assertThat(verified).isPresent();
        assertThat(verified.get().externalId()).isNotBlank();
        assertThat(verified.get().email()).isEqualTo("admin@example.com");
        assertThat(verified.get().emailVerified()).isTrue();
        assertThat(verified.get().accountId()).isNull();
    }

    @Test
    void forged_or_foreign_tokens_are_refused() {
        String token = login("admin@example.com", "admin");
        String tampered = token.substring(0, token.lastIndexOf('.') + 1) + "AAAA";

        assertThat(verifier().verify(tampered)).isEmpty();
        assertThat(verifier().verify("not-a-jwt")).isEmpty();
        KeycloakSettings otherAudience = new KeycloakSettings(settings(false).serverUrl(), "app", "api", "x", "billing", false, null);
        assertThat(new KeycloakTokenVerifier(otherAudience, http, new TieredCache("t", JsonMapper.builder().build(),
                Clock.systemUTC(), 100, null), Clock.systemUTC()).verify(token)).as("aud").isEmpty();
    }

    @Test
    void accounts_are_created_in_keycloak_and_disabling_logs_them_out() {
        KeycloakIdentityProvider provider = new KeycloakIdentityProvider(settings(true), http, Clock.systemUTC());
        Account bob = Account.create("bob@example.com", "Bob", null, false, Set.of("user"));

        String id = provider.register(bob);
        assertThat(id).isNotBlank();
        assertThat(provider.register(bob)).as("already in keycloak: linked").isEqualTo(id);

        String token = login("admin@example.com", "admin");
        KeycloakTokenVerifier verifier = verifier();
        String adminId = verifier.verify(token).orElseThrow().externalId();
        Account admin = Account.create("admin@example.com", "Admin", adminId, true, Set.of("admin"));

        provider.setEnabled(admin, false);
        assertThat(verifier().verify(token)).as("introspection: session closed").isEmpty();
        provider.setEnabled(admin, true);
        assertThat(verifier().verify(login("admin@example.com", "admin"))).as("enabled again").isPresent();
    }
}
