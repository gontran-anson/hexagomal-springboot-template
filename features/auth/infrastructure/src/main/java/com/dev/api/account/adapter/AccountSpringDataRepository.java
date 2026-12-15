package com.dev.api.account.adapter;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

interface AccountSpringDataRepository extends JpaRepository<AccountEntity, UUID>, JpaSpecificationExecutor<AccountEntity> {

    Optional<AccountEntity> findByEmail(String email);

    Optional<AccountEntity> findByExternalId(String externalId);

    @Query("select count(a) from AccountEntity a join a.profiles p where p = :profile"
            + " and a.status = com.dev.api.account.model.AccountStatus.ACTIVE")
    long countActiveWithProfile(String profile);
}
