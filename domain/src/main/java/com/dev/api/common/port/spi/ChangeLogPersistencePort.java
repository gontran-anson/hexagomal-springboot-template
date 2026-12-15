package com.dev.api.common.port.spi;

import com.dev.api.common.model.Change;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;

/** Lecture du journal des modifications (écrit par l'infrastructure, entités {@code @Journaled}). */
public interface ChangeLogPersistencePort {

    /** Les changements d'une table, ou d'un seul enregistrement ({@code entityId} non {@code null}), du plus récent au plus ancien. */
    Page<Change> find(String entity, String entityId, PageQuery query);
}
