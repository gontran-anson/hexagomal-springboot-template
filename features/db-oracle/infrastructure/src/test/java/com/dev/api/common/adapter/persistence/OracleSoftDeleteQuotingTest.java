package com.dev.api.common.adapter.persistence;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OracleSoftDeleteQuotingTest {

    private final OracleSoftDeleteQuoting quoting = new OracleSoftDeleteQuoting();

    @Test
    void quotes_the_soft_delete_column_once() {
        assertThat(quoting.inspect("select a.\"id\" from \"accounts\" a where a.deleted_at is null"))
                .isEqualTo("select a.\"id\" from \"accounts\" a where a.\"deleted_at\" is null");
        assertThat(quoting.inspect("update \"accounts\" set deleted_at=? where \"id\"=?"))
                .isEqualTo("update \"accounts\" set \"deleted_at\"=? where \"id\"=?");
        assertThat(quoting.inspect("select 1 from \"t\" where \"deleted_at\" IS NULL and x_deleted_at = 1"))
                .isEqualTo("select 1 from \"t\" where \"deleted_at\" IS NULL and x_deleted_at = 1");
    }
}
