package com.dev.api.auth.adapter;

import com.dev.api.account.model.Account;
import com.dev.api.auth.model.IssuedToken;
import com.dev.api.auth.model.Secrets;
import com.dev.api.auth.model.VerifiedToken;
import com.dev.api.auth.port.spi.AccessTokenPort;
import com.dev.api.auth.port.spi.TokenVerifierPort;
import com.dev.api.common.port.spi.CachePort;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code app.auth.token = opaque} : jeton aléatoire sans contenu, connu du seul cache (son empreinte → la session).
 * Révocation immédiate et rien à lire dans le jeton. Plusieurs instances, ou jetons qui survivent à un redémarrage :
 * cache Redis ({@code app.cache.driver = redis}) ; sinon le client renouvelle simplement son jeton (refresh).
 */
public final class OpaqueAccessTokens implements AccessTokenPort, TokenVerifierPort {

    private final Duration ttl;
    private final CachePort tokens;
    private final CachePort revoked;
    private final Clock clock;

    public OpaqueAccessTokens(Duration ttl, CachePort cache, Clock clock) {
        this.ttl = ttl;
        this.tokens = cache.namespace("auth-access-tokens");
        this.revoked = cache.namespace("auth-revoked-sessions");
        this.clock = clock;
    }

    @Override
    public IssuedToken issue(Account account, UUID sessionId) {
        String value = Secrets.random();
        Instant expiresAt = clock.instant().plus(ttl);
        tokens.set(Secrets.sha256(value), new VerifiedToken(account.id(), null, account.email(), false, null, sessionId, expiresAt), ttl);
        return new IssuedToken(value, expiresAt);
    }

    @Override
    public void revokeSession(UUID sessionId) {
        revoked.set(sessionId.toString(), Boolean.TRUE, ttl);
    }

    @Override
    public Optional<VerifiedToken> verify(String token) {
        return tokens.get(Secrets.sha256(token), VerifiedToken.class)
                .filter(t -> t.expiresAt().isAfter(clock.instant()))
                .filter(t -> revoked.get(t.sessionId().toString(), Boolean.class).isEmpty());
    }
}
