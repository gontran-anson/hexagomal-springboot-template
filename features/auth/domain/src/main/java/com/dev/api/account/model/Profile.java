package com.dev.api.account.model;

import java.util.Set;

/**
 * Un profil : un groupe de rôles nommé ({@code admin}, {@code user}, {@code editor}…), donné à des comptes.
 * {@code version} : {@code null} tant qu'il n'est pas enregistré (verrouillage optimiste, ADR-0013).
 */
public record Profile(String code, String name, Set<String> roles, Long version) {

    /** Profil de tous les droits, créé par la migration ; ne peut être supprimé. */
    public static final String ADMIN = "admin";

    public Profile {
        roles = Set.copyOf(roles);
    }
}
