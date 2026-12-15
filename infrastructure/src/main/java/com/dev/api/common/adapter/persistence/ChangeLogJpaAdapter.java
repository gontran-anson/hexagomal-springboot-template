package com.dev.api.common.adapter.persistence;

import com.dev.api.common.model.Change;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.spi.ChangeLogPersistencePort;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

@Repository
class ChangeLogJpaAdapter implements ChangeLogPersistencePort {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("changedAt"), Sort.Order.desc("id"));

    private final ChangeLogSpringDataRepository changes;

    ChangeLogJpaAdapter(ChangeLogSpringDataRepository changes) {
        this.changes = changes;
    }

    @Override
    public Page<Change> find(String entity, String entityId, PageQuery query) {
        PageRequest page = PageRequest.of(query.page(), query.size(), NEWEST_FIRST);
        var result = entityId == null ? changes.findByEntity(entity, page) : changes.findByEntityAndEntityId(entity, entityId, page);
        return new Page<>(result.map(ChangeLogEntity::toModel).getContent(), query.page(), query.size(), result.getTotalElements());
    }
}
