package com.dev.api.account.model;

import com.dev.api.common.model.Audit;
import com.dev.api.common.model.Uuids;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Un compte : qui se connecte (l'identité) et ce qu'il peut faire (l'habilitation).
 *
 * Droits effectifs = rôles de ses profils + {@code grantedRoles} − {@code revokedRoles} ({@link #effectiveRoles}).
 * {@code externalId} : l'identifiant chez le fournisseur d'identité externe (Keycloak : {@code sub}), sinon {@code null}.
 * L'e-mail est toujours en minuscules. {@code version} : {@code null} tant qu'il n'est pas enregistré (verrouillage
 * optimiste, ADR-0013) ; chaque {@code with…} la garde, donc un enregistrement concurrent → 409.
 * {@code audit} : qui l'a créé et modifié, et quand ({@link Audit#NONE} tant qu'il n'est pas enregistré).
 */
public record Account(UUID id, String email, String displayName, AccountStatus status, String externalId,
                      boolean emailVerified, Set<String> profiles, Set<String> grantedRoles, Set<String> revokedRoles,
                      Long version, Audit audit) {

    public Account {
        email = normalizeEmail(email);
        profiles = Set.copyOf(profiles);
        grantedRoles = Set.copyOf(grantedRoles);
        revokedRoles = Set.copyOf(revokedRoles);
    }

    public static Account create(String email, String displayName, String externalId, boolean emailVerified, Set<String> profiles) {
        return new Account(Uuids.v7(), email, displayName, AccountStatus.ACTIVE, externalId, emailVerified,
                profiles, Set.of(), Set.of(), null, Audit.NONE);
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    public boolean active() {
        return status == AccountStatus.ACTIVE;
    }

    /** Rôles des profils, plus les ajoutés, moins les retirés. */
    public Set<String> effectiveRoles(Set<String> rolesOfProfiles) {
        var roles = new java.util.TreeSet<>(rolesOfProfiles);
        roles.addAll(grantedRoles);
        roles.removeAll(revokedRoles);
        return roles;
    }

    public Account withIdentity(String email, String displayName) {
        return new Account(id, email, displayName, status, externalId, emailVerified, profiles, grantedRoles, revokedRoles, version, audit);
    }

    public Account withStatus(AccountStatus status) {
        return new Account(id, email, displayName, status, externalId, emailVerified, profiles, grantedRoles, revokedRoles, version, audit);
    }

    public Account withExternalId(String externalId) {
        return new Account(id, email, displayName, status, externalId, emailVerified, profiles, grantedRoles, revokedRoles, version, audit);
    }

    public Account withEmailVerified() {
        return new Account(id, email, displayName, status, externalId, true, profiles, grantedRoles, revokedRoles, version, audit);
    }

    public Account withAccess(Set<String> profiles, Set<String> grantedRoles, Set<String> revokedRoles) {
        return new Account(id, email, displayName, status, externalId, emailVerified, profiles, grantedRoles, revokedRoles, version, audit);
    }
}
