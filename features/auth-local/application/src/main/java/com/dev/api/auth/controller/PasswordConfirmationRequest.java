package com.dev.api.auth.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Le mot de passe, pour confirmer une opération sensible.
 *
 * @param password le mot de passe actuel. Ex. {@code correct horse battery}
 */
public record PasswordConfirmationRequest(@NotBlank @Size(max = 128) String password) {}
