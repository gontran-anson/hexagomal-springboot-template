package com.dev.api.auth.controller;

import com.dev.api.auth.model.AuthSession;

import java.time.Instant;
import java.util.UUID;

/**
 * Une session ouverte (un appareil).
 *
 * @param id         identifiant. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
 * @param startedAt  connexion. Ex. {@code 2026-01-01T10:00:00Z}
 * @param lastUsedAt dernier renouvellement. Ex. {@code 2026-01-02T08:30:00Z}
 * @param expiresAt  fin, sans renouvellement. Ex. {@code 2026-01-16T08:30:00Z}
 * @param ip         adresse du dernier renouvellement. Ex. {@code 203.0.113.7}
 * @param userAgent  navigateur ou application. Ex. {@code Mozilla/5.0 (Macintosh)}
 * @param current    c'est la session de cette requête. Ex. {@code true}
 */
public record SessionResponse(UUID id, Instant startedAt, Instant lastUsedAt, Instant expiresAt, String ip, String userAgent,
                              boolean current) {

    static SessionResponse from(AuthSession s, UUID currentSession) {
        return new SessionResponse(s.id(), s.startedAt(), s.lastUsedAt(), s.expiresAt(), s.ip(), s.userAgent(),
                s.id().equals(currentSession));
    }
}
