package com.dev.api.auth.model;

import java.security.Principal;
import java.util.Set;
import java.util.UUID;

/**
 * L'appelant de la requête en cours, et ses droits effectifs. {@code sessionId} : session locale, sinon {@code null}.
 * Son nom ({@link Principal}) est l'id du compte : stable, quand l'e-mail ou les rôles changent.
 */
public record AuthenticatedAccount(UUID id, String email, String displayName, Set<String> roles, UUID sessionId)
        implements Principal {

    public AuthenticatedAccount {
        roles = Set.copyOf(roles);
    }

    @Override
    public String getName() {
        return id.toString();
    }
}
