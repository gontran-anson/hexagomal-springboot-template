package com.dev.api.account.service;

import com.dev.api.account.fake.InMemoryAccounts;
import com.dev.api.account.port.api.AccessServicePort.ProfileCommand;
import com.dev.api.common.exception.BusinessRuleException;
import com.dev.api.common.exception.ConflictException;
import com.dev.api.common.exception.NotFoundException;
import com.dev.api.common.fake.InMemoryCache;
import com.dev.api.common.model.PageQuery;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessServiceTest {

    private final AccessService access = new AccessService(new InMemoryAccounts.Profiles(), new InMemoryAccounts.Roles(), new InMemoryCache());

    @Test
    void profile_lifecycle() {
        access.createProfile("editor", new ProfileCommand("Rédacteur", Set.of("post:read")));
        assertThat(access.getProfile("editor").roles()).containsExactly("post:read");

        access.updateProfile("editor", new ProfileCommand("Rédaction", Set.of()), null);
        assertThat(access.getProfile("editor").name()).isEqualTo("Rédaction");

        access.deleteProfile("editor");
        assertThatThrownBy(() -> access.getProfile("editor")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void a_stale_version_is_a_conflict() {
        long version = access.createProfile("editor", new ProfileCommand("Rédacteur", Set.of())).version();

        assertThat(access.updateProfile("editor", new ProfileCommand("Rédaction", Set.of()), version).version()).isEqualTo(version + 1);
        assertThatThrownBy(() -> access.updateProfile("editor", new ProfileCommand("x", Set.of()), version))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void rules() {
        assertThatThrownBy(() -> access.createProfile("user", new ProfileCommand("x", Set.of()))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> access.createProfile("x", new ProfileCommand("x", Set.of("nope:read"))))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> access.deleteProfile("admin")).isInstanceOf(BusinessRuleException.class);
        assertThat(access.listRoles(PageQuery.of(0, 100)).items()).hasSize(5);
    }
}
