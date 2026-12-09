package com.dev.api.auth.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Ce qui prouve qu'on est le titulaire d'un compte local : mot de passe (haché), double authentification (TOTP)
 * et codes de secours (hachés), compteur d'échecs. {@code passwordHash} vide : invitation pas encore acceptée.
 */
public record Credential(UUID accountId, String passwordHash, int failedAttempts, Instant lockedUntil,
                         String totpSecret, boolean totpEnabled, long totpLastStep, List<String> recoveryCodes) {

    public Credential {
        recoveryCodes = List.copyOf(recoveryCodes);
    }

    public static Credential of(UUID accountId, String passwordHash) {
        return new Credential(accountId, passwordHash, 0, null, null, false, 0, List.of());
    }

    public boolean lockedAt(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public Credential withPassword(String hash) {
        return new Credential(accountId, hash, 0, null, totpSecret, totpEnabled, totpLastStep, recoveryCodes);
    }

    public Credential withFailures(int failedAttempts, Instant lockedUntil) {
        return new Credential(accountId, passwordHash, failedAttempts, lockedUntil, totpSecret, totpEnabled, totpLastStep, recoveryCodes);
    }

    public Credential withTotp(String secret, boolean enabled, long lastStep, List<String> recoveryCodes) {
        return new Credential(accountId, passwordHash, failedAttempts, lockedUntil, secret, enabled, lastStep, recoveryCodes);
    }
}
