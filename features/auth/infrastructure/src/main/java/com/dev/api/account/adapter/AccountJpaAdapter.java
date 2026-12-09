package com.dev.api.account.adapter;

import com.dev.api.account.model.Account;
import com.dev.api.account.port.spi.AccountPersistencePort;
import com.dev.api.common.adapter.persistence.JpaCrudAdapter;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
class AccountJpaAdapter extends JpaCrudAdapter<Account, AccountEntity, UUID> implements AccountPersistencePort {

    private final AccountSpringDataRepository accounts;

    AccountJpaAdapter(AccountSpringDataRepository jpa) {
        super(jpa);
        this.accounts = jpa;
    }

    @Override
    protected AccountEntity toEntity(Account model) {
        return AccountEntity.from(model);
    }

    @Override
    protected Account toModel(AccountEntity entity) {
        return entity.toModel();
    }

    @Override
    public Optional<Account> findByEmail(String email) {
        return accounts.findByEmail(email).map(AccountEntity::toModel);
    }

    @Override
    public Optional<Account> findByExternalId(String externalId) {
        return accounts.findByExternalId(externalId).map(AccountEntity::toModel);
    }

    @Override
    public long countActiveWithProfile(String profile) {
        return accounts.countActiveWithProfile(profile);
    }
}
