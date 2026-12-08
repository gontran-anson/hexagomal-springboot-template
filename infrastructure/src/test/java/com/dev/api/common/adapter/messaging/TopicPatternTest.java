package com.dev.api.common.adapter.messaging;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class TopicPatternTest {

    @ParameterizedTest
    @CsvSource({
            "order.placed,    order.placed,      true",
            "order.placed,    order.paid,        false",
            "order.*,         order.placed,      true",
            "order.*,         order.placed.eu,   false",
            "order.#,         order.placed.eu,   true",
            "order.#,         order,             true",
            "#,               anything.at.all,   true",
            "*.placed,        order.placed,      true",
            "#.eu,            order.placed.eu,   true",
            "#.eu,            order.placed.us,   false",
    })
    void matches_like_rabbitmq(String pattern, String topic, boolean expected) {
        assertThat(TopicPattern.matches(pattern, topic)).isEqualTo(expected);
    }
}
