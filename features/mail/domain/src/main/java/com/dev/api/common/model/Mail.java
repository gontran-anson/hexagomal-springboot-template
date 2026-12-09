package com.dev.api.common.model;

/** Un e-mail en texte brut. {@code to} : une adresse. */
public record Mail(String to, String subject, String text) {

    public Mail {
        if (to == null || to.isBlank()) throw new IllegalArgumentException("mail without recipient");
    }
}
