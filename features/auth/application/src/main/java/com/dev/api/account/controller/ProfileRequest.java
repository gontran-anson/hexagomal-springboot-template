package com.dev.api.account.controller;

import com.dev.api.account.port.api.AccessServicePort;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * Nom et rôles d'un profil.
 *
 * @param name  nom affiché. Ex. {@code Rédacteur}
 * @param roles ses rôles (voir {@code GET /roles}). Ex. <code>["account:read"]</code>
 */
public record ProfileRequest(@NotBlank @Size(max = 255) String name, @NotNull Set<@NotBlank String> roles) {

    AccessServicePort.ProfileCommand toCommand() {
        return new AccessServicePort.ProfileCommand(name, roles);
    }
}
