package com.dev.api.auth.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Ce qu'un jeton valide prouve. Jeton local : {@code accountId} (et {@code sessionId}). Jeton externe (Keycloak) :
 * {@code externalId} = {@code sub}, plus l'e-mail et le nom, pour retrouver ou créer le compte.
 */
public record VerifiedToken(UUID accountId, String externalId, String email, boolean emailVerified, String displayName,
                            UUID sessionId, Instant expiresAt) {}
