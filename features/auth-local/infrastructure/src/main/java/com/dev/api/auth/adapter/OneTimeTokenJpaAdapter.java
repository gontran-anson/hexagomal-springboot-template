package com.dev.api.auth.adapter;

import com.dev.api.auth.model.OneTimeToken;
import com.dev.api.auth.model.TokenPurpose;
import com.dev.api.auth.port.spi.OneTimeTokenPersistencePort;
import com.dev.api.common.adapter.persistence.JpaCrudAdapter;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
class OneTimeTokenJpaAdapter extends JpaCrudAdapter<OneTimeToken, OneTimeTokenEntity, UUID> implements OneTimeTokenPersistencePort {

    private final OneTimeTokenSpringDataRepository tokens;

    OneTimeTokenJpaAdapter(OneTimeTokenSpringDataRepository jpa) {
        super(jpa);
        this.tokens = jpa;
    }

    @Override
    protected OneTimeTokenEntity toEntity(OneTimeToken model) {
        return OneTimeTokenEntity.from(model);
    }

    @Override
    protected OneTimeToken toModel(OneTimeTokenEntity entity) {
        return entity.toModel();
    }

    @Override
    public Optional<OneTimeToken> findByTokenHash(String tokenHash) {
        return tokens.findByTokenHash(tokenHash).map(OneTimeTokenEntity::toModel);
    }

    @Override
    public void deleteAllOf(UUID accountId, TokenPurpose purpose) {
        tokens.deleteAll(tokens.findByAccountIdAndPurpose(accountId, purpose));
    }
}
