package com.dev.api.auth.controller;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Une adresse e-mail.
 *
 * @param email adresse du compte. Ex. {@code alice@example.com}
 */
public record EmailRequest(@NotBlank @Email @Size(max = 320) String email) {}
