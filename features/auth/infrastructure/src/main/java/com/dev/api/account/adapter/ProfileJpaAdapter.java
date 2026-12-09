package com.dev.api.account.adapter;

import com.dev.api.account.model.Profile;
import com.dev.api.account.port.spi.ProfilePersistencePort;
import com.dev.api.common.adapter.persistence.JpaCrudAdapter;
import org.springframework.stereotype.Repository;

@Repository
class ProfileJpaAdapter extends JpaCrudAdapter<Profile, ProfileEntity, String> implements ProfilePersistencePort {

    ProfileJpaAdapter(ProfileSpringDataRepository jpa) {
        super(jpa);
    }

    @Override
    protected ProfileEntity toEntity(Profile model) {
        return ProfileEntity.from(model);
    }

    @Override
    protected Profile toModel(ProfileEntity entity) {
        return entity.toModel();
    }
}
