package com.dev.api.common.adapter.persistence;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Contre une vraie base (H2) : la validation et surtout l'annulation sont réelles. */
class SpringTransactionAdapterTest {

    private JdbcTemplate jdbc;
    private SpringTransactionAdapter transactions;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:tx-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE accounts (name VARCHAR(10) PRIMARY KEY, balance INT)");
        transactions = new SpringTransactionAdapter(new DataSourceTransactionManager(dataSource));
    }

    @Test
    void all_writes_are_committed_together() {
        String result = transactions.inTransaction(() -> {
            jdbc.update("INSERT INTO accounts VALUES ('alice', 10)");
            jdbc.update("INSERT INTO accounts VALUES ('bob', 20)");
            return "done";
        });

        assertThat(result).isEqualTo("done");
        assertThat(count()).isEqualTo(2);
    }

    @Test
    void an_exception_rolls_back_every_write_and_is_rethrown() {
        assertThatThrownBy(() -> transactions.inTransaction(() -> {
            jdbc.update("INSERT INTO accounts VALUES ('alice', 10)");
            throw new IllegalStateException("insufficient funds");
        })).isInstanceOf(IllegalStateException.class).hasMessage("insufficient funds");

        assertThat(count()).isZero();
    }

    @Test
    void a_nested_call_joins_the_outer_transaction() {
        assertThatThrownBy(() -> transactions.inTransaction(() -> {
            transactions.inTransaction(() -> jdbc.update("INSERT INTO accounts VALUES ('alice', 10)"));
            throw new IllegalStateException("outer fails");
        })).hasMessage("outer fails");

        assertThat(count()).isZero();
    }

    private int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM accounts", Integer.class);
    }
}
