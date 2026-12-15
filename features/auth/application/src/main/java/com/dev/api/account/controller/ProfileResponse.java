package com.dev.api.account.controller;

import com.dev.api.account.model.Profile;

import java.util.Set;

/**
 * Un profil : un groupe de rôles.
 *
 * @param code  identifiant. Ex. {@code editor}
 * @param name  nom affiché. Ex. {@code Rédacteur}
 * @param roles ses rôles. Ex. <code>["account:read"]</code>
 * @param version version, augmentée à chaque modification : la renvoyer dans {@code If-Match}. Ex. {@code 0}
 */
public record ProfileResponse(String code, String name, Set<String> roles, Long version) {

    static ProfileResponse from(Profile p) {
        return new ProfileResponse(p.code(), p.name(), p.roles(), p.version());
    }
}
