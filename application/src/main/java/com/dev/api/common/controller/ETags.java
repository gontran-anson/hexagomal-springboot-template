package com.dev.api.common.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** La version d'une ressource dans {@code ETag} / {@code If-Match} (verrouillage optimiste). */
public final class ETags {

    private ETags() {
    }

    /** {@code 3} → {@code "3"}. */
    public static String of(Long version) {
        return "\"" + version + "\"";
    }

    /** {@code "3"} ou {@code W/"3"} → 3 ; absent ou {@code *} → {@code null} (pas de contrôle). Autre chose → 400. */
    public static Long version(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank() || ifMatch.trim().equals("*")) return null;
        String value = ifMatch.trim().replaceFirst("^W/", "").replace("\"", "");
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "If-Match must be an ETag read from this resource, like \"3\"");
        }
    }
}
