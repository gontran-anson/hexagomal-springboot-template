package com.dev.api.account.port.spi;

import com.dev.api.account.model.Account;

/**
 * Port SPI : le côté « connexion » d'un compte, chez qui l'authentifie.
 *
 * Local : invitation par e-mail à choisir son mot de passe, sessions coupées. Keycloak : utilisateur créé dans le
 * realm (e-mail d'actions envoyé par Keycloak), activé ou désactivé, déconnecté.
 */
public interface IdentityProviderPort {

    /** Compte créé par un administrateur. Rend l'identifiant externe, ou {@code null} (local). */
    String register(Account account);

    /** Compte désactivé ou supprimé ({@code false}) : plus de connexion, sessions coupées ; réactivé ({@code true}). */
    void setEnabled(Account account, boolean enabled);
}
