package com.dev.api.common.adapter.messaging;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

interface OutboxSpringDataRepository extends JpaRepository<OutboxMessageEntity, UUID> {

    @Query("select m from OutboxMessageEntity m where m.claimedUntil is null or m.claimedUntil < :now order by m.createdAt")
    List<OutboxMessageEntity> pending(Instant now, Pageable page);

    /** 1 si cette instance a réservé le message, 0 si une autre l'a pris entre-temps. */
    @Transactional
    @Modifying
    @Query("update OutboxMessageEntity m set m.claimedUntil = :until"
            + " where m.id = :id and (m.claimedUntil is null or m.claimedUntil < :now)")
    int claim(UUID id, Instant now, Instant until);
}
