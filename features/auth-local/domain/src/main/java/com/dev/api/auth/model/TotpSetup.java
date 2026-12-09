package com.dev.api.auth.model;

/** Secret TOTP à saisir dans l'application d'authentification, ou son URI {@code otpauth://} (QR code). */
public record TotpSetup(String secret, String uri) {}
