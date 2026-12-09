package com.dev.api.auth.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Un code de l'application d'authentification.
 *
 * @param code 6 chiffres. Ex. {@code 492039}
 */
public record TotpCodeRequest(@NotBlank @Pattern(regexp = "\\d{6}") String code) {}
