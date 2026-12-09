package com.dev.api.account.controller;

import com.dev.api.account.port.api.AccountServicePort;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

/**
 * Les droits d'un compte, remplacés en entier.
 *
 * @param profiles     ses profils. Ex. <code>["user"]</code>
 * @param grantedRoles rôles ajoutés en plus de ceux de ses profils. Ex. <code>["account:read"]</code>
 * @param revokedRoles rôles retirés, même si un profil les donne. Ex. <code>[]</code>
 */
public record AccountAccessRequest(@NotNull Set<String> profiles, @NotNull Set<String> grantedRoles,
                                   @NotNull Set<String> revokedRoles) {

    AccountServicePort.AccessCommand toCommand() {
        return new AccountServicePort.AccessCommand(profiles, grantedRoles, revokedRoles);
    }
}
