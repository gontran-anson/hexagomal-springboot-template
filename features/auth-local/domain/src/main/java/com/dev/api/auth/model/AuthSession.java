package com.dev.api.auth.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Une connexion (un appareil) : son jeton de renouvellement, haché. À chaque renouvellement il change (rotation) ;
 * l'ancien est gardé ({@code previousRefreshHash}) : s'il resservait, il a été volé, et la session est coupée.
 */
public record AuthSession(UUID id, UUID accountId, String refreshHash, String previousRefreshHash, Instant startedAt,
                          Instant lastUsedAt, Instant expiresAt, String ip, String userAgent) {

    public AuthSession rotate(String refreshHash, Instant now, Instant expiresAt, ClientInfo client) {
        return new AuthSession(id, accountId, refreshHash, this.refreshHash, startedAt, now, expiresAt, client.ip(), client.userAgent());
    }
}
