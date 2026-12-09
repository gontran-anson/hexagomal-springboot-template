package com.dev.api.auth.adapter;

import com.dev.api.account.model.Account;
import com.dev.api.auth.model.IssuedToken;
import com.dev.api.auth.model.VerifiedToken;
import com.dev.api.auth.port.spi.AccessTokenPort;
import com.dev.api.auth.port.spi.TokenVerifierPort;
import com.dev.api.common.port.spi.CachePort;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code app.auth.token = jwt} : jeton signé (HS256, clé {@code app.auth.jwt.secret}), vérifié sans appel à la base.
 * Seule la révocation (déconnexion, compte désactivé) passe par le cache : sa session y est marquée jusqu'à
 * l'expiration du jeton. Plusieurs instances : même secret, et le cache Redis (sinon la révocation reste locale).
 */
public final class JwtAccessTokens implements AccessTokenPort, TokenVerifierPort {

    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final String issuer;
    private final Duration ttl;
    private final CachePort revoked;
    private final Clock clock;

    public JwtAccessTokens(byte[] secret, String issuer, Duration ttl, CachePort cache, Clock clock) {
        if (secret.length < 32) throw new IllegalArgumentException("app.auth.jwt.secret: 32 bytes at least (256 bits)");
        SecretKey key = new SecretKeySpec(secret, "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        this.decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        this.issuer = issuer;
        this.ttl = ttl;
        this.revoked = cache.namespace("auth-revoked-sessions");
        this.clock = clock;
    }

    @Override
    public IssuedToken issue(Account account, UUID sessionId) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(account.id().toString())
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .id(UUID.randomUUID().toString())
                .claim("sid", sessionId.toString())
                .claim("email", account.email())
                .build();
        String value = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new IssuedToken(value, claims.getExpiresAt());
    }

    @Override
    public void revokeSession(UUID sessionId) {
        revoked.set(sessionId.toString(), Boolean.TRUE, ttl);
    }

    @Override
    public Optional<VerifiedToken> verify(String token) {
        Jwt jwt;
        try {
            jwt = decoder.decode(token);
        } catch (JwtException e) {
            return Optional.empty();
        }
        String sid = jwt.getClaimAsString("sid");
        if (sid == null || revoked.get(sid, Boolean.class).isPresent()) return Optional.empty();
        return Optional.of(new VerifiedToken(UUID.fromString(jwt.getSubject()), null, jwt.getClaimAsString("email"), false,
                null, UUID.fromString(sid), jwt.getExpiresAt()));
    }
}
