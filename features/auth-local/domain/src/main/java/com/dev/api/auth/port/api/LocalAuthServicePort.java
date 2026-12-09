package com.dev.api.auth.port.api;

import com.dev.api.account.model.Account;
import com.dev.api.auth.model.AuthSession;
import com.dev.api.auth.model.ClientInfo;
import com.dev.api.auth.model.Tokens;
import com.dev.api.auth.model.TotpSetup;

import java.util.List;
import java.util.UUID;

/**
 * Port API de l'authentification locale. Les erreurs ne disent jamais si un e-mail a un compte (inscription,
 * mot de passe oublié, renvoi : toujours la même réponse ; connexion : « invalid credentials »).
 */
public interface LocalAuthServicePort {

    record RegisterCommand(String email, String password, String displayName) {}

    record LoginCommand(String email, String password, String totpCode) {}

    /** Inscription libre (si ouverte, sinon 403). E-mail déjà pris : la personne est prévenue par e-mail, rien d'autre. */
    void register(RegisterCommand command, ClientInfo client);

    /**
     * Mauvais identifiants, code TOTP manquant ({@code totp code required}) ou faux → 401 ; trop d'échecs → 429 ;
     * compte désactivé ou e-mail non vérifié → 403.
     */
    Tokens login(LoginCommand command, ClientInfo client);

    /** Rotation : l'ancien jeton de renouvellement ne vaut plus rien ; réutilisé, il coupe la session (vol). Invalide → 401. */
    Tokens refresh(String refreshToken, ClientInfo client);

    void logout(UUID accountId, UUID sessionId);

    void logoutEverywhere(UUID accountId);

    /** Lien invalide ou expiré → 422. */
    void verifyEmail(String token);

    void resendVerification(String email, ClientInfo client);

    void requestPasswordReset(String email, ClientInfo client);

    /** Lien invalide ou expiré, mot de passe trop faible → 422. Toutes les sessions sont coupées. */
    void resetPassword(String token, String newPassword);

    /** Mot de passe actuel faux, nouveau trop faible → 422. Les autres sessions sont coupées. */
    void changePassword(UUID accountId, UUID currentSessionId, String currentPassword, String newPassword);

    TotpSetup setupTotp(UUID accountId);

    /** Rend les codes de secours (à usage unique), montrés une seule fois. Code faux → 422. */
    List<String> confirmTotp(UUID accountId, String code);

    /** Mot de passe faux → 422. */
    void disableTotp(UUID accountId, String password);

    List<AuthSession> sessions(UUID accountId);

    /** Inconnue (ou d'un autre compte) → 404. */
    void revokeSession(UUID accountId, UUID sessionId);

    /** Compte créé par un administrateur : e-mail d'invitation pour choisir son mot de passe. */
    void invite(Account account);

    /** Compte désactivé ou supprimé : toutes ses sessions sont coupées. */
    void revokeAllSessions(UUID accountId);

    /** Démarrage : donne ce mot de passe au compte s'il n'en a pas encore. {@code false} : il en avait un. */
    boolean setInitialPassword(UUID accountId, String password);
}
