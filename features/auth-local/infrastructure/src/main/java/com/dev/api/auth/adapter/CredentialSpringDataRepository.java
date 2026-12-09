package com.dev.api.auth.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface CredentialSpringDataRepository extends JpaRepository<CredentialEntity, UUID> {}
