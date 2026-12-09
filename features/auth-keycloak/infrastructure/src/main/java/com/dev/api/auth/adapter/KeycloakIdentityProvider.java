package com.dev.api.auth.adapter;

import com.dev.api.account.model.Account;
import com.dev.api.account.port.spi.IdentityProviderPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Les comptes côté Keycloak, par son API d'administration (jeton du compte de service de l'API) :
 * <ul>
 *   <li>création : l'utilisateur Keycloak (identifiant = e-mail), puis l'e-mail d'actions de Keycloak (vérifier l'adresse,
 *       choisir un mot de passe) — il faut un SMTP configuré dans le realm, sinon seul un avertissement est journalisé ;
 *       une adresse déjà connue de Keycloak est simplement liée ;</li>
 *   <li>désactivation, suppression : utilisateur désactivé et déconnecté partout (jamais supprimé : son historique reste).</li>
 * </ul>
 */
public final class KeycloakIdentityProvider implements IdentityProviderPort {

    private static final Logger log = LoggerFactory.getLogger(KeycloakIdentityProvider.class);
    private static final List<String> FIRST_ACTIONS = List.of("VERIFY_EMAIL", "UPDATE_PASSWORD");

    private final KeycloakSettings settings;
    private final RestClient http;
    private final Clock clock;
    private String adminToken;
    private Instant adminTokenExpiresAt = Instant.EPOCH;

    public KeycloakIdentityProvider(KeycloakSettings settings, RestClient http, Clock clock) {
        this.settings = settings;
        this.http = http;
        this.clock = clock;
    }

    @Override
    public String register(Account account) {
        String id;
        try {
            ResponseEntity<Void> created = http.post().uri(settings.adminUrl() + "/users")
                    .headers(h -> h.setBearerAuth(adminToken()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("username", account.email(), "email", account.email(), "enabled", true,
                            "emailVerified", false, "firstName", account.displayName() == null ? "" : account.displayName(),
                            "requiredActions", FIRST_ACTIONS))
                    .retrieve().toBodilessEntity();
            URI location = created.getHeaders().getLocation();
            id = location.getPath().substring(location.getPath().lastIndexOf('/') + 1);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() != HttpStatus.CONFLICT) throw e;
            id = findByEmail(account.email());                        // déjà dans Keycloak : on lie
            log.info("Utilisateur Keycloak existant lié au compte {}", account.email());
            return id;
        }
        try {
            http.put().uri(settings.adminUrl() + "/users/" + id + "/execute-actions-email")
                    .headers(h -> h.setBearerAuth(adminToken()))
                    .contentType(MediaType.APPLICATION_JSON).body(FIRST_ACTIONS)
                    .retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("E-mail d'actions Keycloak non envoyé à {} (SMTP du realm configuré ?) : {}", account.email(), e.getMessage());
        }
        return id;
    }

    @Override
    public void setEnabled(Account account, boolean enabled) {
        if (account.externalId() == null) return;
        String user = settings.adminUrl() + "/users/" + account.externalId();
        http.put().uri(user).headers(h -> h.setBearerAuth(adminToken()))
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("enabled", enabled))
                .retrieve().toBodilessEntity();
        if (!enabled) {
            http.post().uri(user + "/logout").headers(h -> h.setBearerAuth(adminToken())).retrieve().toBodilessEntity();
        }
    }

    private String findByEmail(String email) {
        List<?> users = http.get().uri(settings.adminUrl() + "/users?exact=true&email={email}", email)
                .headers(h -> h.setBearerAuth(adminToken())).retrieve().body(List.class);
        if (users == null || users.isEmpty()) throw new IllegalStateException("Keycloak: conflict but no user with email " + email);
        return String.valueOf(((Map<?, ?>) users.get(0)).get("id"));
    }

    /** Jeton du compte de service (client credentials), gardé jusqu'à 30 s de sa fin. */
    private synchronized String adminToken() {
        if (adminToken != null && clock.instant().isBefore(adminTokenExpiresAt)) return adminToken;
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "client_credentials");
        Map<?, ?> body = http.post().uri(settings.issuer() + "/protocol/openid-connect/token")
                .headers(h -> h.setBasicAuth(settings.clientId(), settings.clientSecret()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                .retrieve().body(Map.class);
        adminToken = String.valueOf(body.get("access_token"));
        adminTokenExpiresAt = clock.instant().plusSeconds(((Number) body.get("expires_in")).longValue() - 30);
        return adminToken;
    }
}
