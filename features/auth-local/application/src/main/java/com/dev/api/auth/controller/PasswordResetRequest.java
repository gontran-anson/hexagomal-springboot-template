package com.dev.api.auth.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Un nouveau mot de passe, avec le jeton du lien reçu par e-mail.
 *
 * @param token    le paramètre {@code token} du lien. Ex. {@code Q2hhbmdlIG1lIGlzIGEgbGluayB0b2tlbg}
 * @param password le nouveau mot de passe. Ex. {@code a brand new password}
 */
public record PasswordResetRequest(@NotBlank @Size(max = 256) String token, @NotBlank @Size(max = 128) String password) {}
