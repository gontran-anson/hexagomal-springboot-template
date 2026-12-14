package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.api.MessageHandler;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InMemoryMessageBusTest {

    record OrderPlaced(String orderId, int amount) {}

    private final List<MessageHandler<?>> handlers = new ArrayList<>();
    private final InMemoryMessageBus bus = new InMemoryMessageBus(() -> handlers, JsonMapper.builder().build());

    @Test
    void delivers_to_matching_handlers_after_json_round_trip() {
        List<OrderPlaced> exact = new ArrayList<>();
        List<OrderPlaced> wildcard = new ArrayList<>();
        List<OrderPlaced> other = new ArrayList<>();
        handlers.add(MessageHandler.of("order.placed", OrderPlaced.class, exact::add));
        handlers.add(MessageHandler.of("order.*", OrderPlaced.class, wildcard::add));
        handlers.add(MessageHandler.of("user.created", OrderPlaced.class, other::add));

        bus.send("order.placed", "{\"orderId\":\"o-1\",\"amount\":42}");

        assertThat(exact).containsExactly(new OrderPlaced("o-1", 42));
        assertThat(wildcard).containsExactly(new OrderPlaced("o-1", 42));
        assertThat(other).isEmpty();
    }

    @Test
    void a_failing_handler_does_not_break_the_others_nor_the_publisher() {
        List<OrderPlaced> received = new ArrayList<>();
        handlers.add(MessageHandler.of("order.placed", OrderPlaced.class, m -> {
            throw new IllegalStateException("boom");
        }));
        handlers.add(MessageHandler.of("order.placed", OrderPlaced.class, received::add));

        bus.send("order.placed", "{\"orderId\":\"o-1\",\"amount\":42}");

        assertThat(received).hasSize(1);
    }
}
