package com.dev.api.account.controller;

import com.dev.api.account.port.api.AccountServicePort;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * Un compte à créer.
 *
 * @param email       adresse de connexion, unique. Ex. {@code alice@example.com}
 * @param displayName nom affiché. Ex. {@code Alice Martin}
 * @param profiles    profils donnés au compte. Ex. <code>["user"]</code>
 */
public record AccountRequest(@NotBlank @Email @Size(max = 320) String email, @Size(max = 255) String displayName,
                             @NotNull Set<@NotBlank String> profiles) {

    AccountServicePort.CreateCommand toCommand() {
        return new AccountServicePort.CreateCommand(email, displayName, profiles);
    }
}
