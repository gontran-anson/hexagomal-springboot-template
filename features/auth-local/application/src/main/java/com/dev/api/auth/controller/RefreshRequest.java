package com.dev.api.auth.controller;

import jakarta.validation.constraints.Size;

/**
 * Un renouvellement.
 *
 * @param refreshToken le jeton de renouvellement reçu ; vide en mode cookie (lu dans le cookie). Ex. {@code 9b1c…}
 */
public record RefreshRequest(@Size(max = 256) String refreshToken) {}
