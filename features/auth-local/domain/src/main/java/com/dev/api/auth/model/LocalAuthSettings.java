package com.dev.api.auth.model;

import java.time.Duration;
import java.util.Set;

/**
 * Réglages de l'authentification locale ({@code app.auth.local.*}). Une valeur absente prend sa valeur par défaut.
 * Liens : {@code {token}} est remplacé par le jeton à usage unique.
 */
public record LocalAuthSettings(Duration accessTokenTtl, Duration refreshTokenTtl, Duration sessionMaxAge,
                                int maxFailedAttempts, Duration lockDuration, int passwordMinLength,
                                boolean requireVerifiedEmail, boolean registrationEnabled, int rateLimitPerMinute,
                                String verifyEmailLink, String resetPasswordLink, Duration verifyEmailTtl,
                                Duration resetPasswordTtl, Duration inviteTtl, String totpIssuer, Set<String> defaultProfiles) {

    public LocalAuthSettings {
        accessTokenTtl = or(accessTokenTtl, Duration.ofMinutes(15));
        refreshTokenTtl = or(refreshTokenTtl, Duration.ofDays(14));
        sessionMaxAge = or(sessionMaxAge, Duration.ofDays(90));
        maxFailedAttempts = maxFailedAttempts > 0 ? maxFailedAttempts : 5;
        lockDuration = or(lockDuration, Duration.ofMinutes(15));
        passwordMinLength = passwordMinLength > 0 ? passwordMinLength : 12;
        rateLimitPerMinute = rateLimitPerMinute > 0 ? rateLimitPerMinute : 20;
        verifyEmailLink = or(verifyEmailLink, "http://localhost:3000/verify-email?token={token}");
        resetPasswordLink = or(resetPasswordLink, "http://localhost:3000/reset-password?token={token}");
        verifyEmailTtl = or(verifyEmailTtl, Duration.ofDays(1));
        resetPasswordTtl = or(resetPasswordTtl, Duration.ofHours(1));
        inviteTtl = or(inviteTtl, Duration.ofDays(7));
        totpIssuer = or(totpIssuer, "API");
        defaultProfiles = defaultProfiles == null ? Set.of() : Set.copyOf(defaultProfiles);
    }

    private static <T> T or(T value, T fallback) {
        return value == null ? fallback : value;
    }
}
