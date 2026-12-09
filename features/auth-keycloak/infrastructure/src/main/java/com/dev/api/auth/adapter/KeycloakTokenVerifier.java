package com.dev.api.auth.adapter;

import com.dev.api.auth.model.VerifiedToken;
import com.dev.api.auth.port.spi.TokenVerifierPort;
import com.dev.api.common.port.spi.CachePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;

/**
 * Jeton Keycloak, en deux temps :
 * <ol>
 *   <li>signature, émetteur, expiration (et {@code aud}), vérifiés ici avec les clés publiques du realm (JWKS, en cache) ;</li>
 *   <li>introspection ({@code app.auth.keycloak.introspect}) : Keycloak confirme que le jeton est encore actif
 *       (session pas fermée, utilisateur pas désactivé). La réponse est gardée en cache ({@link CachePort} : mémoire,
 *       ou Redis partagé) jusqu'à min(expiration du jeton, {@code introspection-cache-ttl}) : un aller-retour par jeton,
 *       pas par requête.</li>
 * </ol>
 * Keycloak injoignable pendant l'introspection : jeton refusé (on ne laisse pas passer ce qu'on n'a pas pu vérifier).
 */
public final class KeycloakTokenVerifier implements TokenVerifierPort {

    private static final Logger log = LoggerFactory.getLogger(KeycloakTokenVerifier.class);

    /** Réponse d'introspection mise en cache. */
    public record Introspection(boolean active) {}

    private final KeycloakSettings settings;
    private final NimbusJwtDecoder decoder;
    private final RestClient http;
    private final CachePort introspections;
    private final Clock clock;

    public KeycloakTokenVerifier(KeycloakSettings settings, RestClient http, CachePort cache, Clock clock) {
        this.settings = settings;
        this.decoder = NimbusJwtDecoder.withJwkSetUri(settings.issuer() + "/protocol/openid-connect/certs").build();
        OAuth2TokenValidator<Jwt> validator = JwtValidators.createDefaultWithIssuer(settings.issuer());
        if (settings.audience() != null && !settings.audience().isBlank()) {
            validator = new DelegatingOAuth2TokenValidator<>(validator, new JwtClaimValidator<Collection<String>>("aud",
                    aud -> aud != null && aud.contains(settings.audience())));
        }
        this.decoder.setJwtValidator(validator);
        this.http = http;
        this.introspections = cache.namespace("keycloak-introspection");
        this.clock = clock;
    }

    @Override
    public Optional<VerifiedToken> verify(String token) {
        Jwt jwt;
        try {
            jwt = decoder.decode(token);
        } catch (JwtException e) {
            return Optional.empty();
        }
        if (settings.introspect() && !active(token, jwt.getExpiresAt())) return Optional.empty();
        String name = jwt.getClaimAsString("name") != null ? jwt.getClaimAsString("name") : jwt.getClaimAsString("preferred_username");
        return Optional.of(new VerifiedToken(null, jwt.getSubject(), jwt.getClaimAsString("email"),
                Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified")), name, null, jwt.getExpiresAt()));
    }

    private boolean active(String token, Instant expiresAt) {
        Duration untilExpiry = Duration.between(clock.instant(), expiresAt);
        Duration ttl = untilExpiry.compareTo(settings.introspectionCacheTtl()) < 0 ? untilExpiry : settings.introspectionCacheTtl();
        if (ttl.isNegative() || ttl.isZero()) return false;
        Introspection result = introspections.getOrSet(sha256(token), Introspection.class, ttl, () -> introspect(token));
        return result != null && result.active();
    }

    /** {@code null} si Keycloak ne répond pas : rien n'est mis en cache, le jeton est refusé cette fois-ci. */
    private Introspection introspect(String token) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("token", token);
        try {
            Map<?, ?> body = http.post().uri(settings.issuer() + "/protocol/openid-connect/token/introspect")
                    .headers(h -> h.setBasicAuth(settings.clientId(), settings.clientSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(Map.class);
            return new Introspection(body != null && Boolean.TRUE.equals(body.get("active")));
        } catch (RestClientException e) {
            log.warn("Introspection Keycloak impossible : jeton refusé ({})", e.getMessage());
            return null;
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
