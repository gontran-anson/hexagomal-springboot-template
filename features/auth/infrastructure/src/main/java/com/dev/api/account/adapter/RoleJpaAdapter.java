package com.dev.api.account.adapter;

import com.dev.api.account.model.Role;
import com.dev.api.account.port.spi.RolePersistencePort;
import com.dev.api.common.adapter.persistence.JpaCrudAdapter;
import org.springframework.stereotype.Repository;

@Repository
class RoleJpaAdapter extends JpaCrudAdapter<Role, RoleEntity, String> implements RolePersistencePort {

    RoleJpaAdapter(RoleSpringDataRepository jpa) {
        super(jpa);
    }

    @Override
    protected RoleEntity toEntity(Role model) {
        return RoleEntity.from(model);
    }

    @Override
    protected Role toModel(RoleEntity entity) {
        return entity.toModel();
    }
}
