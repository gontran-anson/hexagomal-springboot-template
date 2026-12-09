package com.dev.api.auth.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Des identifiants.
 *
 * @param email    adresse de connexion. Ex. {@code alice@example.com}
 * @param password mot de passe. Ex. {@code correct horse battery}
 * @param totpCode si la double authentification est active : code à 6 chiffres de l'application, ou un code de
 *                 secours. Ex. {@code 492039}
 */
public record LoginRequest(@NotBlank @Size(max = 320) String email, @NotBlank @Size(max = 128) String password,
                           @Size(max = 32) String totpCode) {}
