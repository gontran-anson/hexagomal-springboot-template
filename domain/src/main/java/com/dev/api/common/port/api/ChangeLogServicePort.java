package com.dev.api.common.port.api;

import com.dev.api.common.model.Change;
import com.dev.api.common.model.Page;
import com.dev.api.common.model.PageQuery;

/** Qui a changé quoi, et quand : le journal des modifications, du plus récent au plus ancien. */
public interface ChangeLogServicePort {

    /** {@code entityId} {@code null} : toute la table {@code entity}. */
    Page<Change> list(String entity, String entityId, PageQuery query);
}
