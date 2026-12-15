package com.dev.api.account.controller;

import com.dev.api.account.model.Profile;

import java.time.Instant;
import java.util.Set;

/**
 * Un profil : un groupe de rôles.
 *
 * @param code  identifiant. Ex. {@code editor}
 * @param name  nom affiché. Ex. {@code Rédacteur}
 * @param roles ses rôles. Ex. <code>["account:read"]</code>
 * @param version version, augmentée à chaque modification : la renvoyer dans {@code If-Match}. Ex. {@code 0}
 * @param createdAt date de création. Ex. {@code 2026-01-31T10:00:00Z}
 * @param createdBy identifiant du compte qui l'a créé (absent pour les données de la migration). Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
 * @param updatedAt date de la dernière modification. Ex. {@code 2026-01-31T10:00:00Z}
 * @param updatedBy identifiant du compte qui l'a modifié en dernier. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
 */
public record ProfileResponse(String code, String name, Set<String> roles, Long version,
                              Instant createdAt, String createdBy, Instant updatedAt, String updatedBy) {

    static ProfileResponse from(Profile p) {
        return new ProfileResponse(p.code(), p.name(), p.roles(), p.version(),
                p.audit().createdAt(), p.audit().createdBy(), p.audit().updatedAt(), p.audit().updatedBy());
    }
}
