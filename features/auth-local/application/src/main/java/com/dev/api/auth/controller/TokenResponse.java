package com.dev.api.auth.controller;

import com.dev.api.auth.model.Tokens;

import java.time.Instant;

/**
 * Les jetons d'une session. En mode cookie ({@code app.auth.cookie.enabled}), ils sont dans des cookies
 * {@code HttpOnly} et les champs {@code accessToken} et {@code refreshToken} sont vides.
 *
 * @param tokenType             toujours {@code Bearer}. Ex. {@code Bearer}
 * @param accessToken           à envoyer dans {@code Authorization: Bearer …} ; court. Ex. {@code eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOi…}
 * @param accessTokenExpiresAt  fin de validité du jeton d'accès. Ex. {@code 2026-01-01T10:15:00Z}
 * @param refreshToken          à échanger contre de nouveaux jetons ({@code POST /auth/refresh}), une seule fois. Ex. {@code 9b1c…}
 * @param refreshTokenExpiresAt fin de la session sans renouvellement. Ex. {@code 2026-01-15T10:00:00Z}
 */
public record TokenResponse(String tokenType, String accessToken, Instant accessTokenExpiresAt, String refreshToken,
                            Instant refreshTokenExpiresAt) {

    static TokenResponse from(Tokens tokens, boolean inCookies) {
        return new TokenResponse("Bearer", inCookies ? null : tokens.accessToken(), tokens.accessTokenExpiresAt(),
                inCookies ? null : tokens.refreshToken(), tokens.refreshTokenExpiresAt());
    }
}
