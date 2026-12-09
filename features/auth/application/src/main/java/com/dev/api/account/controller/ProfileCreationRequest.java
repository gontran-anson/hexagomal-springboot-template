package com.dev.api.account.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * Un profil à créer.
 *
 * @param code  identifiant, en minuscules, chiffres et tirets. Ex. {@code editor}
 * @param name  nom affiché. Ex. {@code Rédacteur}
 * @param roles ses rôles (voir {@code GET /roles}). Ex. <code>["account:read"]</code>
 */
public record ProfileCreationRequest(@NotBlank @Pattern(regexp = "[a-z0-9-]{1,64}") String code,
                                     @NotBlank @Size(max = 255) String name, @NotNull Set<@NotBlank String> roles) {

    ProfileRequest withoutCode() {
        return new ProfileRequest(name, roles);
    }
}
