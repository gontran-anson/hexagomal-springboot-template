package com.dev.api.auth.controller;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;

import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;

/**
 * Transport des jetons par cookies ({@code app.auth.cookie.*}), pour un navigateur : jetons {@code HttpOnly}, donc
 * illisibles par le JavaScript de la page (XSS). Le cookie de renouvellement n'est envoyé qu'à {@code /auth}.
 * Sans cookie, le client garde les jetons et envoie {@code Authorization: Bearer …}.
 */
public record AuthCookies(boolean enabled, String accessName, String refreshName, boolean secure, String sameSite) {

    private static final String REFRESH_PATH = "/auth";

    public Optional<String> read(HttpServletRequest request, String name) {
        if (!enabled || request.getCookies() == null) return Optional.empty();
        return Arrays.stream(request.getCookies()).filter(c -> c.getName().equals(name)).map(Cookie::getValue).findFirst();
    }

    public ResponseCookie access(String value, Duration maxAge) {
        return cookie(accessName, value, "/", maxAge);
    }

    public ResponseCookie refresh(String value, Duration maxAge) {
        return cookie(refreshName, value, REFRESH_PATH, maxAge);
    }

    public ResponseCookie[] cleared() {
        return new ResponseCookie[]{cookie(accessName, "", "/", Duration.ZERO), cookie(refreshName, "", REFRESH_PATH, Duration.ZERO)};
    }

    private ResponseCookie cookie(String name, String value, String path, Duration maxAge) {
        return ResponseCookie.from(name, value).httpOnly(true).secure(secure).sameSite(sameSite).path(path).maxAge(maxAge).build();
    }
}
