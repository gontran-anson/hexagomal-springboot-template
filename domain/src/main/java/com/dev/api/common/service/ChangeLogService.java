package com.dev.api.common.service;

import com.dev.api.common.model.Change;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;
import com.dev.api.common.port.api.ChangeLogServicePort;
import com.dev.api.common.port.spi.ChangeLogPersistencePort;

public final class ChangeLogService implements ChangeLogServicePort {

    private final ChangeLogPersistencePort changes;

    public ChangeLogService(ChangeLogPersistencePort changes) {
        this.changes = changes;
    }

    @Override
    public Page<Change> list(String entity, String entityId, PageQuery query) {
        return changes.find(entity, entityId, query);
    }
}
