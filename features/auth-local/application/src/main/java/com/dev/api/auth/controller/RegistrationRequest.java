package com.dev.api.auth.controller;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Une inscription.
 *
 * @param email       adresse de connexion, à confirmer par le lien reçu. Ex. {@code alice@example.com}
 * @param password    au moins 12 caractères (réglable), 72 octets au plus. Ex. {@code correct horse battery}
 * @param displayName nom affiché. Ex. {@code Alice Martin}
 */
public record RegistrationRequest(@NotBlank @Email @Size(max = 320) String email, @NotBlank @Size(max = 128) String password,
                                  @Size(max = 255) String displayName) {}
