package com.dev.api.common.adapter.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface ChangeLogSpringDataRepository extends JpaRepository<ChangeLogEntity, UUID> {

    Page<ChangeLogEntity> findByEntity(String entity, Pageable page);

    Page<ChangeLogEntity> findByEntityAndEntityId(String entity, String entityId, Pageable page);
}
