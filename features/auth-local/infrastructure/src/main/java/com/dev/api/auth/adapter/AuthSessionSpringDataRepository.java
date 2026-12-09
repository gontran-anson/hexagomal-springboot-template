package com.dev.api.auth.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AuthSessionSpringDataRepository extends JpaRepository<AuthSessionEntity, UUID> {

    Optional<AuthSessionEntity> findByRefreshHash(String refreshHash);

    Optional<AuthSessionEntity> findByPreviousRefreshHash(String refreshHash);

    List<AuthSessionEntity> findByAccountIdOrderByLastUsedAtDesc(UUID accountId);
}
