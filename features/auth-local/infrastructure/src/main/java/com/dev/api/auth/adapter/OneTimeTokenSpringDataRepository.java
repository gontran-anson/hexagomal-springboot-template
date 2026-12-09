package com.dev.api.auth.adapter;

import com.dev.api.auth.model.TokenPurpose;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface OneTimeTokenSpringDataRepository extends JpaRepository<OneTimeTokenEntity, UUID> {

    Optional<OneTimeTokenEntity> findByTokenHash(String tokenHash);

    List<OneTimeTokenEntity> findByAccountIdAndPurpose(UUID accountId, TokenPurpose purpose);
}
