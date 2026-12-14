package com.dev.api.common.controller;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ETagsTest {

    @Test
    void if_match_gives_back_the_version_of_the_etag() {
        assertThat(ETags.version(ETags.of(3L))).isEqualTo(3L);
        assertThat(ETags.version("W/\"3\"")).isEqualTo(3L);
    }

    @Test
    void no_if_match_means_no_check() {
        assertThat(ETags.version(null)).isNull();
        assertThat(ETags.version("*")).isNull();
    }

    @Test
    void anything_else_is_a_bad_request() {
        assertThatThrownBy(() -> ETags.version("\"abc\"")).isInstanceOf(ResponseStatusException.class);
    }
}
