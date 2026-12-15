package com.dev.api.account.port.api;

import com.dev.api.account.model.Profile;
import com.dev.api.account.model.Role;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;

import java.util.Set;

/** Port API du catalogue des droits : profils (modifiables) et rôles (fixés par les migrations). */
public interface AccessServicePort {

    record ProfileCommand(String name, Set<String> roles) {}

    /** Code déjà pris → 409 ; rôle inconnu → 422. */
    Profile createProfile(String code, ProfileCommand command);

    /** Inconnu → 404. */
    Profile getProfile(String code);

    Page<Profile> listProfiles(PageQuery query);

    /** Inconnu → 404 ; rôle inconnu → 422 ; {@code version} attendue ({@code null} : pas de contrôle) périmée → 409. */
    Profile updateProfile(String code, ProfileCommand command, Long version);

    /** Inconnu → 404 ; {@code admin} → 422. Les comptes qui l'avaient perdent ses rôles. */
    void deleteProfile(String code);

    Page<Role> listRoles(PageQuery query);
}
