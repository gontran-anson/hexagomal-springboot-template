package com.dev.api.auth.model;

import java.util.Set;
import java.util.UUID;

/** L'appelant de la requête en cours, et ses droits effectifs. {@code sessionId} : session locale, sinon {@code null}. */
public record AuthenticatedAccount(UUID id, String email, String displayName, Set<String> roles, UUID sessionId) {

    public AuthenticatedAccount {
        roles = Set.copyOf(roles);
    }
}
