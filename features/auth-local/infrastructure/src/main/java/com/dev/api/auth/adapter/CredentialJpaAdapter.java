package com.dev.api.auth.adapter;

import com.dev.api.auth.model.Credential;
import com.dev.api.auth.port.spi.CredentialPersistencePort;
import com.dev.api.common.adapter.persistence.JpaCrudAdapter;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
class CredentialJpaAdapter extends JpaCrudAdapter<Credential, CredentialEntity, UUID> implements CredentialPersistencePort {

    CredentialJpaAdapter(CredentialSpringDataRepository jpa) {
        super(jpa);
    }

    @Override
    protected CredentialEntity toEntity(Credential model) {
        return CredentialEntity.from(model);
    }

    @Override
    protected Credential toModel(CredentialEntity entity) {
        return entity.toModel();
    }
}
