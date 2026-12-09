package com.dev.api.account.model;

import java.util.Set;

/** Un profil : un groupe de rôles nommé ({@code admin}, {@code user}, {@code editor}…), donné à des comptes. */
public record Profile(String code, String name, Set<String> roles) {

    /** Profil de tous les droits, créé par la migration ; ne peut être supprimé. */
    public static final String ADMIN = "admin";

    public Profile {
        roles = Set.copyOf(roles);
    }
}
