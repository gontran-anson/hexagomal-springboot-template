package com.dev.api.account.controller;

import com.dev.api.account.model.Account;

import java.util.Set;
import java.util.UUID;

/**
 * Le compte connecté.
 *
 * @param id            identifiant. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
 * @param email         adresse de connexion. Ex. {@code alice@example.com}
 * @param displayName   nom affiché. Ex. {@code Alice Martin}
 * @param emailVerified l'adresse a été confirmée. Ex. {@code true}
 * @param profiles      ses profils. Ex. <code>["user"]</code>
 * @param roles         ses droits effectifs : ce que l'interface peut afficher. Ex. <code>["account:read"]</code>
 */
public record MeResponse(UUID id, String email, String displayName, boolean emailVerified, Set<String> profiles, Set<String> roles) {

    static MeResponse from(Account a, Set<String> roles) {
        return new MeResponse(a.id(), a.email(), a.displayName(), a.emailVerified(), a.profiles(), roles);
    }
}
