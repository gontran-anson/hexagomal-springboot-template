package com.dev.api.account.controller;

import com.dev.api.account.model.Role;

/**
 * Un rôle : un droit élémentaire.
 *
 * @param code        {@code ressource:action}. Ex. {@code account:read}
 * @param description ce qu'il permet. Ex. {@code Lire les comptes}
 */
public record RoleResponse(String code, String description) {

    static RoleResponse from(Role r) {
        return new RoleResponse(r.code(), r.description());
    }
}
