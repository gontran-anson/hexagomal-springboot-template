package com.dev.api.auth;

import com.dev.api.account.model.Account;
import com.dev.api.account.model.Profile;
import com.dev.api.account.port.api.AccountServicePort;
import com.dev.api.account.port.spi.AccountPersistencePort;
import com.dev.api.account.port.spi.IdentityProviderPort;
import com.dev.api.auth.adapter.BCryptPasswordHasher;
import com.dev.api.auth.adapter.JwtAccessTokens;
import com.dev.api.auth.adapter.OpaqueAccessTokens;
import com.dev.api.auth.adapter.RfcTotp;
import com.dev.api.auth.model.LocalAuthSettings;
import com.dev.api.auth.model.Secrets;
import com.dev.api.auth.port.api.LocalAuthServicePort;
import com.dev.api.auth.port.spi.AccessTokenPort;
import com.dev.api.auth.port.spi.CredentialPersistencePort;
import com.dev.api.auth.port.spi.OneTimeTokenPersistencePort;
import com.dev.api.auth.port.spi.PasswordHasherPort;
import com.dev.api.auth.port.spi.SessionPersistencePort;
import com.dev.api.auth.port.spi.TotpPort;
import com.dev.api.auth.service.LocalAuthService;
import com.dev.api.common.port.spi.CachePort;
import com.dev.api.common.port.spi.MailPort;
import com.dev.api.common.port.spi.TransactionPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Set;

/** Authentification locale (outil auth-local) : comptes et mots de passe chez nous, jetons émis par l'API. */
@Configuration
public class LocalAuthConfiguration {

    private static final Logger log = LoggerFactory.getLogger(LocalAuthConfiguration.class);

    @Bean
    LocalAuthSettings localAuthSettings(Environment environment, @Value("${app.auth.default-profiles:user}") Set<String> defaultProfiles) {
        LocalAuthSettings s = Binder.get(environment).bind("app.auth.local", LocalAuthSettings.class)
                .orElseGet(() -> new LocalAuthSettings(null, null, null, 0, null, 0, true, true, 0, null, null, null, null, null, null, null));
        return new LocalAuthSettings(s.accessTokenTtl(), s.refreshTokenTtl(), s.sessionMaxAge(), s.maxFailedAttempts(),
                s.lockDuration(), s.passwordMinLength(), s.requireVerifiedEmail(), s.registrationEnabled(), s.rateLimitPerMinute(),
                s.verifyEmailLink(), s.resetPasswordLink(), s.verifyEmailTtl(), s.resetPasswordTtl(), s.inviteTtl(),
                s.totpIssuer(), defaultProfiles);
    }

    @Bean
    PasswordHasherPort passwordHasher(@Value("${app.auth.local.bcrypt-strength:12}") int strength) {
        return new BCryptPasswordHasher(strength);
    }

    @Bean
    TotpPort totp() {
        return new RfcTotp();
    }

    @Bean
    @ConditionalOnProperty(name = "app.auth.token", havingValue = "jwt", matchIfMissing = true)
    JwtAccessTokens jwtAccessTokens(LocalAuthSettings settings, CachePort cache, @Value("${app.auth.jwt.secret:}") String secret,
                                    @Value("${spring.application.name}") String issuer) {
        byte[] key = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isBlank()) {
            log.warn("app.auth.jwt.secret vide : clé aléatoire, les jetons ne survivent pas à un redémarrage et ne valent "
                    + "que sur cette instance. En production : JWT_SECRET (32 caractères au moins).");
            key = new byte[32];
            new SecureRandom().nextBytes(key);
        }
        return new JwtAccessTokens(key, issuer, settings.accessTokenTtl(), cache, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnProperty(name = "app.auth.token", havingValue = "opaque")
    OpaqueAccessTokens opaqueAccessTokens(LocalAuthSettings settings, CachePort cache) {
        return new OpaqueAccessTokens(settings.accessTokenTtl(), cache, Clock.systemUTC());
    }

    @Bean
    LocalAuthServicePort localAuthService(LocalAuthSettings settings, AccountPersistencePort accounts, CredentialPersistencePort credentials,
                                          SessionPersistencePort sessions, OneTimeTokenPersistencePort oneTimeTokens,
                                          PasswordHasherPort hasher, AccessTokenPort accessTokens, TotpPort totp, MailPort mail,
                                          CachePort cache, TransactionPort transactions) {
        return new LocalAuthService(settings, accounts, credentials, sessions, oneTimeTokens, hasher, accessTokens, totp, mail,
                cache, transactions, Clock.systemUTC());
    }

    /** Compte créé par un administrateur : invitation par e-mail ; désactivé ou supprimé : sessions fermées. */
    @Bean
    IdentityProviderPort localIdentityProvider(LocalAuthServicePort local) {
        return new IdentityProviderPort() {
            @Override
            public String register(Account account) {
                local.invite(account);
                return null;
            }

            @Override
            public void setEnabled(Account account, boolean enabled) {
                if (!enabled) local.revokeAllSessions(account.id());
            }
        };
    }

    /**
     * Au démarrage : le compte administrateur ({@code app.auth.admin.email}) et son mot de passe
     * ({@code app.auth.local.admin-password}) s'il n'en a pas. Mot de passe vide : un mot de passe aléatoire est
     * choisi et écrit une fois dans le journal.
     */
    @Bean
    ApplicationRunner adminAccount(AccountServicePort accounts, LocalAuthServicePort local,
                                   @Value("${app.auth.admin.email:}") String email,
                                   @Value("${app.auth.local.admin-password:}") String password) {
        return args -> {
            if (email.isBlank()) return;
            Account admin = accounts.ensureExists(email, "Administrateur", Set.of(Profile.ADMIN));
            String chosen = password.isBlank() ? Secrets.code(20) : password;
            if (local.setInitialPassword(admin.id(), chosen) && password.isBlank()) {
                log.warn("Compte administrateur {} créé, mot de passe {} (à changer ; ou fixer app.auth.local.admin-password).",
                        email, chosen);
            }
        };
    }
}
