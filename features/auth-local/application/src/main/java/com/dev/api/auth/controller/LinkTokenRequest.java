package com.dev.api.auth.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Le jeton d'un lien reçu par e-mail.
 *
 * @param token le paramètre {@code token} du lien. Ex. {@code Q2hhbmdlIG1lIGlzIGEgbGluayB0b2tlbg}
 */
public record LinkTokenRequest(@NotBlank @Size(max = 256) String token) {}
