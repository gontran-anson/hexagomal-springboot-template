package com.dev.api.common.model;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ObjectKeyTest {

    @ParameterizedTest
    @ValueSource(strings = {"a.png", "avatars/2026/3f2a.png", "x/y_z-1.tar.gz"})
    void valid_keys_are_accepted(String key) {
        assertThat(ObjectKey.validate(key)).isEqualTo(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/abs", "a/../b", "../a", "a/..", "a//b", "a/", "a b", "a\\b", ".", "./a", "é.png", "..hidden", "a/.env"})
    void keys_that_could_escape_or_confuse_the_storage_are_refused(String key) {
        assertThatThrownBy(() -> ObjectKey.validate(key)).isInstanceOf(IllegalArgumentException.class);
    }
}
