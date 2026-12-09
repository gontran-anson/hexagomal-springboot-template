package com.dev.api.auth.service;

import com.dev.api.account.fake.InMemoryAccounts;
import com.dev.api.account.model.Account;
import com.dev.api.account.model.AccountStatus;
import com.dev.api.account.service.AccountService;
import com.dev.api.auth.model.AuthenticatedAccount;
import com.dev.api.auth.model.VerifiedToken;
import com.dev.api.common.exception.ForbiddenException;
import com.dev.api.common.exception.UnauthorizedException;
import com.dev.api.common.fake.InMemoryCache;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthenticationServiceTest {

    private final InMemoryAccounts.Accounts accounts = new InMemoryAccounts.Accounts();
    private final AccountService accountService = new AccountService(accounts, new InMemoryAccounts.Profiles(),
            new InMemoryAccounts.Roles(), new InMemoryAccounts.Identity(), new InMemoryCache());
    private final Map<String, VerifiedToken> tokens = new HashMap<>();
    private final AuthenticationService service = new AuthenticationService(
            token -> Optional.ofNullable(tokens.get(token)), accounts, accountService, Set.of("user"));

    private static VerifiedToken external(String sub, String email, boolean verified) {
        return new VerifiedToken(null, sub, email, verified, "Alice", null, Instant.now().plusSeconds(60));
    }

    @Test
    void an_invalid_token_is_unauthorized() {
        assertThatThrownBy(() -> service.authenticate("nope")).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void a_local_token_gives_the_account_and_its_roles() {
        Account admin = accountService.ensureExists("admin@example.com", "Admin", Set.of("admin"));
        UUID session = UUID.randomUUID();
        tokens.put("t", new VerifiedToken(admin.id(), null, null, false, null, session, Instant.now().plusSeconds(60)));

        AuthenticatedAccount me = service.authenticate("t");

        assertThat(me.id()).isEqualTo(admin.id());
        assertThat(me.sessionId()).isEqualTo(session);
        assertThat(me.roles()).contains("account:write");
    }

    @Test
    void a_disabled_account_is_forbidden() {
        Account alice = accounts.save(Account.create("alice@example.com", "Alice", "sub-1", true, Set.of()).withStatus(AccountStatus.DISABLED));
        tokens.put("t", external("sub-1", "alice@example.com", true));

        assertThatThrownBy(() -> service.authenticate("t")).isInstanceOf(ForbiddenException.class);
        assertThat(alice.active()).isFalse();
    }

    @Test
    void an_unknown_external_identity_gets_an_account_with_the_default_profiles() {
        tokens.put("t", external("sub-1", "Alice@Example.com", true));

        AuthenticatedAccount me = service.authenticate("t");
        AuthenticatedAccount again = service.authenticate("t");

        Account created = accounts.findByExternalId("sub-1").orElseThrow();
        assertThat(again.id()).isEqualTo(me.id()).isEqualTo(created.id());
        assertThat(created.email()).isEqualTo("alice@example.com");
        assertThat(created.profiles()).containsExactly("user");
    }

    @Test
    void an_account_created_before_the_first_login_is_linked_by_verified_email() {
        Account admin = accountService.ensureExists("admin@example.com", "Admin", Set.of("admin"));
        tokens.put("t", external("sub-9", "admin@example.com", true));

        assertThat(service.authenticate("t").id()).isEqualTo(admin.id());
        assertThat(accounts.findById(admin.id()).orElseThrow().externalId()).isEqualTo("sub-9");
    }

    @Test
    void an_unverified_email_never_takes_over_an_existing_account() {
        accountService.ensureExists("admin@example.com", "Admin", Set.of("admin"));
        tokens.put("t", external("sub-evil", "admin@example.com", false));

        assertThatThrownBy(() -> service.authenticate("t")).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void identity_changes_at_the_provider_are_followed() {
        tokens.put("t", external("sub-1", "alice@example.com", true));
        service.authenticate("t");
        tokens.put("t", new VerifiedToken(null, "sub-1", "alice@new.example.com", true, "Alice M.", null, Instant.now()));

        AuthenticatedAccount me = service.authenticate("t");

        assertThat(me.email()).isEqualTo("alice@new.example.com");
        assertThat(me.displayName()).isEqualTo("Alice M.");
    }
}
