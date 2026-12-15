package com.dev.api.account.service;

import com.dev.api.account.fake.InMemoryAccounts;
import com.dev.api.account.model.Account;
import com.dev.api.account.model.AccountStatus;
import com.dev.api.account.port.api.AccessServicePort.ProfileCommand;
import com.dev.api.account.port.api.AccountServicePort.AccessCommand;
import com.dev.api.account.port.api.AccountServicePort.CreateCommand;
import com.dev.api.account.port.api.AccountServicePort.UpdateCommand;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.fake.InMemoryCache;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountServiceTest {

    private final InMemoryAccounts.Accounts accounts = new InMemoryAccounts.Accounts();
    private final InMemoryAccounts.Profiles profiles = new InMemoryAccounts.Profiles();
    private final InMemoryAccounts.Roles roles = new InMemoryAccounts.Roles();
    private final InMemoryAccounts.Identity identity = new InMemoryAccounts.Identity();
    private final InMemoryCache cache = new InMemoryCache();
    private final AccountService service = new AccountService(accounts, profiles, roles, identity, cache);
    private final AccessService access = new AccessService(profiles, roles, cache);

    private Account create(String email, String... profileCodes) {
        return service.create(new CreateCommand(email, "Name", Set.of(profileCodes)));
    }

    @Test
    void create_normalizes_the_email_and_registers_at_the_identity_provider() {
        Account created = create(" Alice@Example.COM ", "user");

        assertThat(created.email()).isEqualTo("alice@example.com");
        assertThat(created.externalId()).isEqualTo("ext-alice@example.com");
        assertThat(created.emailVerified()).isFalse();
        assertThat(identity.calls).containsExactly("register alice@example.com");
    }

    @Test
    void create_refuses_a_used_email_and_an_unknown_profile() {
        create("alice@example.com", "user");

        assertThatThrownBy(() -> create("ALICE@example.com", "user")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> create("bob@example.com", "nope")).isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void create_leaves_no_account_when_the_identity_provider_fails() {
        identity.failure = new IllegalStateException("keycloak down");

        assertThatThrownBy(() -> create("alice@example.com", "user")).hasMessage("keycloak down");
        assertThat(accounts.findByEmail("alice@example.com")).isEmpty();
    }

    @Test
    void effective_roles_are_profile_roles_plus_granted_minus_revoked() {
        Account alice = create("alice@example.com", "admin");
        create("root@example.com", "admin");

        service.updateAccess(alice.id(), new AccessCommand(Set.of("admin", "user"), Set.of("post:read"), Set.of("account:write")));

        assertThat(service.rolesOf(alice.id())).containsExactlyInAnyOrder("account:read", "access:read", "access:write", "post:read");
    }

    @Test
    void roles_are_cached_and_refreshed_when_a_profile_changes() {
        Account alice = create("alice@example.com", "user");
        assertThat(service.rolesOf(alice.id())).isEmpty();

        access.updateProfile("user", new ProfileCommand("Utilisateur", Set.of("post:read")), null);

        assertThat(service.rolesOf(alice.id())).containsExactly("post:read");
    }

    @Test
    void access_refuses_unknown_roles() {
        Account alice = create("alice@example.com", "user");

        assertThatThrownBy(() -> service.updateAccess(alice.id(), new AccessCommand(Set.of("user"), Set.of("nope:read"), Set.of())))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void the_last_active_administrator_cannot_be_disabled_deleted_or_demoted() {
        Account root = create("root@example.com", "admin");

        assertThatThrownBy(() -> service.update(root.id(), new UpdateCommand("Root", AccountStatus.DISABLED), null))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.delete(root.id())).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> service.updateAccess(root.id(), new AccessCommand(Set.of("user"), Set.of(), Set.of())))
                .isInstanceOf(BusinessRuleException.class);

        create("second@example.com", "admin");
        service.update(root.id(), new UpdateCommand("Root", AccountStatus.DISABLED), null);
        assertThat(identity.calls).contains("disable root@example.com");
    }

    @Test
    void delete_cuts_the_connection_then_hides_the_account() {
        Account alice = create("alice@example.com", "user");

        service.delete(alice.id());

        assertThat(identity.calls).contains("disable alice@example.com");
        assertThatThrownBy(() -> service.get(alice.id())).isInstanceOf(NotFoundException.class);
        assertThat(service.rolesOf(alice.id())).isEmpty();
    }

    @Test
    void ensure_exists_creates_once_without_the_identity_provider() {
        Account first = service.ensureExists("Admin@Example.com", "Admin", Set.of("admin"));
        Account second = service.ensureExists("admin@example.com", "Admin", Set.of("admin"));

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(first.emailVerified()).isTrue();
        assertThat(identity.calls).isEmpty();
    }

    @Test
    void unknown_account_is_not_found() {
        assertThatThrownBy(() -> service.get(UUID.randomUUID())).isInstanceOf(NotFoundException.class);
    }
}
