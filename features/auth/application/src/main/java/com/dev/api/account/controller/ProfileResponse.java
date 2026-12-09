package com.dev.api.account.controller;

import com.dev.api.account.model.Profile;

import java.util.Set;

/**
 * Un profil : un groupe de rôles.
 *
 * @param code  identifiant. Ex. {@code editor}
 * @param name  nom affiché. Ex. {@code Rédacteur}
 * @param roles ses rôles. Ex. <code>["account:read"]</code>
 */
public record ProfileResponse(String code, String name, Set<String> roles) {

    static ProfileResponse from(Profile p) {
        return new ProfileResponse(p.code(), p.name(), p.roles());
    }
}
