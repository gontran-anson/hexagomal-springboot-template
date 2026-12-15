package com.dev.api.common.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PageQueryTest {

    @Test
    void out_of_range_values_are_brought_back_within_bounds() {
        assertThat(PageQuery.of(-3, 0)).isEqualTo(PageQuery.of(0, 1));
        assertThat(PageQuery.of(2, 10_000).size()).isEqualTo(PageQuery.MAX_SIZE);
    }

    @Test
    void total_pages_rounds_up() {
        assertThat(new Page<>(List.of(), 0, 10, 21).totalPages()).isEqualTo(3);
        assertThat(new Page<>(List.of(), 0, 10, 0).totalPages()).isZero();
    }

    @Test
    void empty_filters_are_ignored() {
        PageQuery query = PageQuery.of(0, 10).in("status", null).in("status", List.of()).between("amount", null, null)
                .search(null, "title").search("  ", "title");

        assertThat(query.filters()).isEmpty();
    }

    @Test
    void search_spans_its_fields() {
        PageQuery.Filter search = PageQuery.of(0, 10).search(" exam ", "title", "summary").filters().get(0);

        assertThat(search.operator()).isEqualTo(PageQuery.Operator.SEARCH);
        assertThat(search.fields()).containsExactly("title", "summary");
        assertThat(search.values()).isEqualTo(List.of("exam"));
    }

    @Test
    void between_keeps_only_the_given_bounds() {
        assertThat(PageQuery.of(0, 10).between("age", 18, null).filters())
                .containsExactly(new PageQuery.Filter("age", PageQuery.Operator.GTE, List.of(18)));
    }
}
