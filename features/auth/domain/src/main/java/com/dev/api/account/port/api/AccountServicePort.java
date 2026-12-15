package com.dev.api.account.port.api;

import com.dev.api.account.model.Account;
import com.dev.api.account.model.AccountStatus;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;

import java.util.Set;
import java.util.UUID;

/** Port API des comptes : identité et habilitation (profils, rôles ajoutés ou retirés). */
public interface AccountServicePort {

    record CreateCommand(String email, String displayName, Set<String> profiles) {}

    record UpdateCommand(String displayName, AccountStatus status) {}

    record AccessCommand(Set<String> profiles, Set<String> grantedRoles, Set<String> revokedRoles) {}

    /** E-mail déjà pris → 409 ; profil inconnu → 422. Le fournisseur d'identité crée la connexion (invitation). */
    Account create(CreateCommand command);

    /** Inconnu → 404. */
    Account get(UUID id);

    Page<Account> list(PageQuery query);

    /**
     * Inconnu → 404 ; désactiver le dernier administrateur → 422 ; {@code version} (attendue, {@code null} : pas de
     * contrôle) différente de l'actuelle, ou modification concurrente → 409.
     */
    Account update(UUID id, UpdateCommand command, Long version);

    /** Le compte change son propre nom. */
    Account rename(UUID id, String displayName);

    /** Suppression logique, connexion coupée. Inconnu → 404 ; dernier administrateur → 422. */
    void delete(UUID id);

    /** Remplace profils et rôles ajoutés/retirés. Inconnu → 404 ; profil ou rôle inconnu, dernier administrateur → 422. */
    Account updateAccess(UUID id, AccessCommand command);

    /** Droits effectifs (en cache, invalidé à chaque changement de profil ou d'accès). */
    Set<String> rolesOf(UUID id);

    /** Démarrage : le compte de cet e-mail, créé (vérifié, sans fournisseur d'identité) s'il manque. */
    Account ensureExists(String email, String displayName, Set<String> profiles);
}
