package com.dev.api.account.controller;

import jakarta.validation.constraints.Size;

/**
 * Ce que le compte connecté peut changer lui-même.
 *
 * @param displayName nom affiché. Ex. {@code Alice Martin}
 */
public record MeRequest(@Size(max = 255) String displayName) {}
