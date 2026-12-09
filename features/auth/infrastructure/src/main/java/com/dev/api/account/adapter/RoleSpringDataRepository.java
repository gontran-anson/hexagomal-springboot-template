package com.dev.api.account.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

interface RoleSpringDataRepository extends JpaRepository<RoleEntity, String> {}
