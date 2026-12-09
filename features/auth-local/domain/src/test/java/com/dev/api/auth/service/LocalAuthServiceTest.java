package com.dev.api.auth.service;

import com.dev.api.account.fake.InMemoryAccounts;
import com.dev.api.account.model.Account;
import com.dev.api.account.model.AccountStatus;
import com.dev.api.auth.model.AuthSession;
import com.dev.api.auth.model.ClientInfo;
import com.dev.api.auth.model.Credential;
import com.dev.api.auth.model.IssuedToken;
import com.dev.api.auth.model.LocalAuthSettings;
import com.dev.api.auth.model.OneTimeToken;
import com.dev.api.auth.model.TokenPurpose;
import com.dev.api.auth.model.Tokens;
import com.dev.api.auth.port.api.LocalAuthServicePort.LoginCommand;
import com.dev.api.auth.port.api.LocalAuthServicePort.RegisterCommand;
import com.dev.api.auth.port.spi.AccessTokenPort;
import com.dev.api.auth.port.spi.CredentialPersistencePort;
import com.dev.api.auth.port.spi.OneTimeTokenPersistencePort;
import com.dev.api.auth.port.spi.PasswordHasherPort;
import com.dev.api.auth.port.spi.SessionPersistencePort;
import com.dev.api.auth.port.spi.TotpPort;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ForbiddenException;
import com.dev.api.common.exception.TooManyRequestsException;
import com.dev.api.common.exception.UnauthorizedException;
import com.dev.api.common.fake.InMemoryCache;
import com.dev.api.common.fake.InMemoryCrudPersistence;
import com.dev.api.common.fake.InMemoryTransactions;
import com.dev.api.common.model.Mail;
import com.dev.api.common.model.PageQuery;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests unitaires de l'authentification locale : sans Spring, avec des fakes (pas de mocks). */
class LocalAuthServiceTest {

    static final String PASSWORD = "correct horse battery";
    static final ClientInfo CLIENT = new ClientInfo("10.0.0.1", "JUnit");

    /** Horloge qu'on avance à la main. */
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-01-01T10:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    static class Credentials extends InMemoryCrudPersistence<Credential, UUID> implements CredentialPersistencePort {
        Credentials() { super(Credential::accountId); }
    }

    static class Sessions extends InMemoryCrudPersistence<AuthSession, UUID> implements SessionPersistencePort {
        Sessions() { super(AuthSession::id); }
        List<AuthSession> all() { return findAll(PageQuery.of(0, 100)).items(); }
        @Override public Optional<AuthSession> findByRefreshHash(String h) { return all().stream().filter(s -> h.equals(s.refreshHash())).findFirst(); }
        @Override public Optional<AuthSession> findByPreviousRefreshHash(String h) { return all().stream().filter(s -> h.equals(s.previousRefreshHash())).findFirst(); }
        @Override public List<AuthSession> findByAccount(UUID id) { return all().stream().filter(s -> s.accountId().equals(id)).toList(); }
    }

    static class OneTimeTokens extends InMemoryCrudPersistence<OneTimeToken, UUID> implements OneTimeTokenPersistencePort {
        OneTimeTokens() { super(OneTimeToken::id); }
        List<OneTimeToken> all() { return findAll(PageQuery.of(0, 100)).items(); }
        @Override public Optional<OneTimeToken> findByTokenHash(String h) { return all().stream().filter(t -> t.tokenHash().equals(h)).findFirst(); }
        @Override public void deleteAllOf(UUID id, TokenPurpose p) {
            all().stream().filter(t -> t.accountId().equals(id) && t.purpose() == p).forEach(t -> deleteById(t.id()));
        }
    }

    /** Jetons d'accès : « access-<session> » ; les sessions révoquées sont retenues. */
    static class AccessTokens implements AccessTokenPort {
        final Set<UUID> revoked = new HashSet<>();
        @Override public IssuedToken issue(Account account, UUID sessionId) { return new IssuedToken("access-" + sessionId, Instant.MAX); }
        @Override public void revokeSession(UUID sessionId) { revoked.add(sessionId); }
    }

    /** Le code valide est le pas de temps courant, sur 6 chiffres. */
    static class Totp implements TotpPort {
        @Override public String newSecret() { return "SECRET"; }
        @Override public OptionalLong matchingStep(String secret, String code, Instant now) {
            long step = now.getEpochSecond() / 30;
            return code.equals(code(now)) ? OptionalLong.of(step) : OptionalLong.empty();
        }
        static String code(Instant now) { return String.format("%06d", now.getEpochSecond() / 30 % 1_000_000); }
    }

    static final PasswordHasherPort HASHER = new PasswordHasherPort() {
        @Override public String hash(String password) { return "hash:" + password; }
        @Override public boolean matches(String password, String hash) { return hash.equals("hash:" + password); }
    };

    private final TestClock clock = new TestClock();
    private final InMemoryAccounts.Accounts accounts = new InMemoryAccounts.Accounts();
    private final Credentials credentials = new Credentials();
    private final Sessions sessions = new Sessions();
    private final AccessTokens accessTokens = new AccessTokens();
    private final List<Mail> mails = new ArrayList<>();
    private final LocalAuthSettings settings = new LocalAuthSettings(null, null, null, 3, null, 12, true, true, 1000,
            "https://app/verify?token={token}", "https://app/reset?token={token}", null, null, null, "Test", Set.of("user"));
    private final LocalAuthService service = new LocalAuthService(settings, accounts, credentials, sessions, new OneTimeTokens(),
            HASHER, accessTokens, new Totp(), mails::add, new InMemoryCache(clock), new InMemoryTransactions(), clock);

    private String lastLinkToken() {
        Matcher m = Pattern.compile("token=(\\S+)").matcher(mails.get(mails.size() - 1).text());
        assertThat(m.find()).as("a link in the last mail").isTrue();
        return m.group(1);
    }

    private Account registeredAndVerified(String email) {
        service.register(new RegisterCommand(email, PASSWORD, "Alice"), CLIENT);
        service.verifyEmail(lastLinkToken());
        return accounts.findByEmail(email).orElseThrow();
    }

    private Tokens login(String email, String password) {
        return service.login(new LoginCommand(email, password, null), CLIENT);
    }

    @Test
    void register_verify_then_login() {
        service.register(new RegisterCommand("Alice@Example.com", PASSWORD, "Alice"), CLIENT);

        assertThat(mails).singleElement().extracting(Mail::subject).isEqualTo("Confirmez votre adresse e-mail");
        assertThatThrownBy(() -> login("alice@example.com", PASSWORD)).isInstanceOf(ForbiddenException.class).hasMessage("email not verified");

        service.verifyEmail(lastLinkToken());
        Tokens tokens = login("alice@example.com", PASSWORD);

        Account alice = accounts.findByEmail("alice@example.com").orElseThrow();
        assertThat(alice.profiles()).containsExactly("user");
        assertThat(tokens.accessToken()).isEqualTo("access-" + tokens.sessionId());
        assertThat(service.sessions(alice.id())).hasSize(1);
    }

    @Test
    void a_verification_link_works_once() {
        service.register(new RegisterCommand("alice@example.com", PASSWORD, "Alice"), CLIENT);
        String token = lastLinkToken();
        service.verifyEmail(token);

        assertThatThrownBy(() -> service.verifyEmail(token)).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void registering_a_used_email_creates_nothing_and_tells_its_owner() {
        registeredAndVerified("alice@example.com");

        service.register(new RegisterCommand("alice@example.com", "another password!", "Mallory"), CLIENT);

        assertThat(mails.get(mails.size() - 1).subject()).isEqualTo("Vous avez déjà un compte");
        assertThat(login("alice@example.com", PASSWORD)).isNotNull();
    }

    @Test
    void weak_passwords_are_refused() {
        assertThatThrownBy(() -> service.register(new RegisterCommand("a@example.com", "short", null), CLIENT))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.register(new RegisterCommand("a@example.com", "aaaaaaaaaaaaaa", null), CLIENT))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.register(new RegisterCommand("a@example.com", "é".repeat(40), null), CLIENT))
                .as("more than 72 bytes").isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void wrong_or_unknown_credentials_say_the_same_thing() {
        registeredAndVerified("alice@example.com");

        assertThatThrownBy(() -> login("alice@example.com", "wrong password!")).hasMessage("invalid credentials");
        assertThatThrownBy(() -> login("nobody@example.com", PASSWORD)).hasMessage("invalid credentials");
    }

    @Test
    void too_many_failures_lock_the_account_for_a_while() {
        registeredAndVerified("alice@example.com");
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> login("alice@example.com", "wrong password!")).isInstanceOf(UnauthorizedException.class);
        }

        assertThatThrownBy(() -> login("alice@example.com", PASSWORD)).isInstanceOf(TooManyRequestsException.class);

        clock.advance(Duration.ofMinutes(16));
        assertThat(login("alice@example.com", PASSWORD)).isNotNull();
    }

    @Test
    void a_disabled_account_cannot_log_in() {
        Account alice = registeredAndVerified("alice@example.com");
        accounts.save(alice.withStatus(AccountStatus.DISABLED));

        assertThatThrownBy(() -> login("alice@example.com", PASSWORD)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void refresh_rotates_and_a_reused_refresh_token_kills_the_session() {
        registeredAndVerified("alice@example.com");
        Tokens first = login("alice@example.com", PASSWORD);

        Tokens second = service.refresh(first.refreshToken(), CLIENT);
        assertThat(second.sessionId()).isEqualTo(first.sessionId());
        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());

        assertThatThrownBy(() -> service.refresh(first.refreshToken(), CLIENT)).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> service.refresh(second.refreshToken(), CLIENT)).as("stolen: whole session revoked")
                .isInstanceOf(UnauthorizedException.class);
        assertThat(accessTokens.revoked).contains(first.sessionId());
    }

    @Test
    void sessions_expire_when_idle_and_at_their_maximum_age() {
        registeredAndVerified("alice@example.com");
        Tokens tokens = login("alice@example.com", PASSWORD);
        clock.advance(Duration.ofDays(15));

        assertThatThrownBy(() -> service.refresh(tokens.refreshToken(), CLIENT)).hasMessage("session expired");

        Tokens active = login("alice@example.com", PASSWORD);
        for (int i = 0; i < 8; i++) {                          // 80 jours d'activité : jamais 14 jours sans renouveler
            clock.advance(Duration.ofDays(10));
            active = service.refresh(active.refreshToken(), CLIENT);
        }
        Tokens last = active;
        clock.advance(Duration.ofDays(11));
        assertThatThrownBy(() -> service.refresh(last.refreshToken(), CLIENT)).as("90 days max").hasMessage("session expired");
    }

    @Test
    void logout_revokes_one_session_logout_everywhere_all() {
        Account alice = registeredAndVerified("alice@example.com");
        Tokens phone = login("alice@example.com", PASSWORD);
        Tokens laptop = login("alice@example.com", PASSWORD);

        service.logout(alice.id(), phone.sessionId());
        assertThat(service.sessions(alice.id())).extracting(AuthSession::id).containsExactly(laptop.sessionId());

        service.logoutEverywhere(alice.id());
        assertThat(service.sessions(alice.id())).isEmpty();
        assertThat(accessTokens.revoked).contains(phone.sessionId(), laptop.sessionId());
    }

    @Test
    void password_reset_by_email_link_closes_all_sessions() {
        Account alice = registeredAndVerified("alice@example.com");
        login("alice@example.com", PASSWORD);

        service.requestPasswordReset("alice@example.com", CLIENT);
        service.resetPassword(lastLinkToken(), "a brand new password");

        assertThat(service.sessions(alice.id())).isEmpty();
        assertThat(mails.get(mails.size() - 1).subject()).isEqualTo("Votre mot de passe a été changé");
        assertThat(login("alice@example.com", "a brand new password")).isNotNull();
    }

    @Test
    void password_reset_of_an_unknown_email_sends_nothing_and_is_rate_limited_per_account() {
        registeredAndVerified("alice@example.com");
        int before = mails.size();

        service.requestPasswordReset("nobody@example.com", CLIENT);
        service.requestPasswordReset("alice@example.com", CLIENT);
        service.requestPasswordReset("alice@example.com", CLIENT);

        assertThat(mails).hasSize(before + 1);
    }

    @Test
    void change_password_keeps_the_current_session_only() {
        Account alice = registeredAndVerified("alice@example.com");
        Tokens current = login("alice@example.com", PASSWORD);
        login("alice@example.com", PASSWORD);

        assertThatThrownBy(() -> service.changePassword(alice.id(), current.sessionId(), "wrong password!", "another long password"))
                .isInstanceOf(BusinessRuleException.class);
        service.changePassword(alice.id(), current.sessionId(), PASSWORD, "another long password");

        assertThat(service.sessions(alice.id())).extracting(AuthSession::id).containsExactly(current.sessionId());
    }

    @Test
    void two_factor_authentication() {
        Account alice = registeredAndVerified("alice@example.com");
        assertThat(service.setupTotp(alice.id()).uri()).startsWith("otpauth://totp/Test%3Aalice%40example.com?secret=SECRET");
        List<String> recovery = service.confirmTotp(alice.id(), Totp.code(clock.now));
        assertThat(recovery).hasSize(10).doesNotHaveDuplicates();

        assertThatThrownBy(() -> login("alice@example.com", PASSWORD)).hasMessage("totp code required");
        clock.advance(Duration.ofSeconds(30));
        String code = Totp.code(clock.now);
        assertThat(service.login(new LoginCommand("alice@example.com", PASSWORD, code), CLIENT)).isNotNull();
        assertThatThrownBy(() -> service.login(new LoginCommand("alice@example.com", PASSWORD, code), CLIENT))
                .as("replay").hasMessage("invalid totp code");

        assertThat(service.login(new LoginCommand("alice@example.com", PASSWORD, recovery.get(0)), CLIENT)).isNotNull();
        assertThatThrownBy(() -> service.login(new LoginCommand("alice@example.com", PASSWORD, recovery.get(0)), CLIENT))
                .as("recovery codes are single use").hasMessage("invalid totp code");

        service.disableTotp(alice.id(), PASSWORD);
        assertThat(login("alice@example.com", PASSWORD)).isNotNull();
    }

    @Test
    void an_invited_account_chooses_its_password_through_the_link() {
        Account bob = accounts.save(Account.create("bob@example.com", "Bob", null, false, Set.of("user")));

        service.invite(bob);
        assertThatThrownBy(() -> login("bob@example.com", PASSWORD)).hasMessage("invalid credentials");
        service.resetPassword(lastLinkToken(), PASSWORD);

        assertThat(login("bob@example.com", PASSWORD)).isNotNull();
        assertThat(accounts.findById(bob.id()).orElseThrow().emailVerified()).isTrue();
    }

    @Test
    void initial_password_is_set_once() {
        Account admin = accounts.save(Account.create("admin@example.com", "Admin", null, true, Set.of("admin")));

        assertThat(service.setInitialPassword(admin.id(), PASSWORD)).isTrue();
        assertThat(service.setInitialPassword(admin.id(), "something else entirely")).isFalse();

        assertThat(login("admin@example.com", PASSWORD)).isNotNull();
    }

    @Test
    void requests_are_limited_per_address() {
        LocalAuthService strict = new LocalAuthService(new LocalAuthSettings(null, null, null, 0, null, 0, true, true, 2,
                null, null, null, null, null, null, Set.of()), accounts, credentials, sessions, new OneTimeTokens(), HASHER,
                accessTokens, new Totp(), mails::add, new InMemoryCache(clock), new InMemoryTransactions(), clock);

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> strict.login(new LoginCommand("x@example.com", PASSWORD, null), CLIENT))
                    .isInstanceOf(UnauthorizedException.class);
        }
        assertThatThrownBy(() -> strict.login(new LoginCommand("x@example.com", PASSWORD, null), CLIENT))
                .isInstanceOf(TooManyRequestsException.class);
        assertThatThrownBy(() -> strict.login(new LoginCommand("x@example.com", PASSWORD, null), new ClientInfo("10.0.0.2", null)))
                .as("another address").isInstanceOf(UnauthorizedException.class);
    }
}
