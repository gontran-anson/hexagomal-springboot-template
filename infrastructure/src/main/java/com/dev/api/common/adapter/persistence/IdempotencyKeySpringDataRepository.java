package com.dev.api.common.adapter.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface IdempotencyKeySpringDataRepository extends JpaRepository<IdempotencyKeyEntity, String> {

    @Transactional
    @Modifying
    @Query("delete from IdempotencyKeyEntity k where k.createdAt < :before")
    int deleteCreatedBefore(Instant before);
}
