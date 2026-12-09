package com.dev.api.auth.model;

/** D'où vient la requête : limite par adresse, liste des sessions. */
public record ClientInfo(String ip, String userAgent) {

    public ClientInfo {
        if (userAgent != null && userAgent.length() > 255) userAgent = userAgent.substring(0, 255);
    }
}
