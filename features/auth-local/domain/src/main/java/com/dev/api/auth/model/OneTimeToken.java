package com.dev.api.auth.model;

import java.time.Instant;
import java.util.UUID;

/** Un lien envoyé par e-mail (vérification, mot de passe) : à usage unique, haché, daté. */
public record OneTimeToken(UUID id, UUID accountId, TokenPurpose purpose, String tokenHash, Instant expiresAt) {}
