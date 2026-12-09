package com.dev.api.account.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

interface ProfileSpringDataRepository extends JpaRepository<ProfileEntity, String> {}
