package com.dev.api.auth.model;

import java.time.Instant;
import java.util.UUID;

/** Le résultat d'une connexion ou d'un renouvellement. */
public record Tokens(UUID sessionId, String accessToken, Instant accessTokenExpiresAt, String refreshToken, Instant refreshTokenExpiresAt) {}
