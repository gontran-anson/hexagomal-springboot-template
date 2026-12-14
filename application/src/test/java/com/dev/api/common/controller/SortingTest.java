package com.dev.api.common.controller;

import com.dev.api.common.model.PageQuery.Order;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SortingTest {

    @Test
    void a_minus_sign_sorts_descending() {
        assertThat(Sorting.parse("-createdAt, title", Set.of("title", "createdAt")))
                .containsExactly(Order.desc("createdAt"), Order.asc("title"));
    }

    @Test
    void no_sort_means_the_default_order() {
        assertThat(Sorting.parse(null, Set.of("title"))).isEqualTo(List.of());
    }

    @Test
    void an_unknown_field_is_a_bad_request() {
        assertThatThrownBy(() -> Sorting.parse("password", Set.of("title")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("unknown sort 'password'");
    }
}
