package com.dev.api.account.controller;

import com.dev.api.account.model.Account;

import java.util.Set;

/**
 * Les droits d'un compte.
 *
 * @param profiles     ses profils. Ex. <code>["user"]</code>
 * @param grantedRoles rôles ajoutés à ceux de ses profils. Ex. <code>["account:read"]</code>
 * @param revokedRoles rôles retirés. Ex. <code>[]</code>
 * @param roles        droits effectifs : rôles des profils + ajoutés − retirés. Ex. <code>["account:read"]</code>
 */
public record AccountAccessResponse(Set<String> profiles, Set<String> grantedRoles, Set<String> revokedRoles, Set<String> roles) {

    static AccountAccessResponse from(Account a, Set<String> roles) {
        return new AccountAccessResponse(a.profiles(), a.grantedRoles(), a.revokedRoles(), roles);
    }
}
