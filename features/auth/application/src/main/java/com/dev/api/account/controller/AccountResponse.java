package com.dev.api.account.controller;

import com.dev.api.account.model.Account;
import com.dev.api.account.model.AccountStatus;

import java.util.Set;
import java.util.UUID;

/**
 * Un compte.
 *
 * @param id            identifiant. Ex. {@code 3f2a9c1e-8b7d-4e21-9a55-0c6f1d2b7e10}
 * @param email         adresse de connexion. Ex. {@code alice@example.com}
 * @param displayName   nom affiché. Ex. {@code Alice Martin}
 * @param status        {@code ACTIVE} ou {@code DISABLED}. Ex. {@code ACTIVE}
 * @param emailVerified l'adresse a été confirmée. Ex. {@code true}
 * @param profiles      ses profils. Ex. <code>["user"]</code>
 * @param version       version, augmentée à chaque modification : la renvoyer dans {@code If-Match}. Ex. {@code 0}
 */
public record AccountResponse(UUID id, String email, String displayName, AccountStatus status, boolean emailVerified,
                              Set<String> profiles, Long version) {

    static AccountResponse from(Account a) {
        return new AccountResponse(a.id(), a.email(), a.displayName(), a.status(), a.emailVerified(), a.profiles(), a.version());
    }
}
