package com.dev.api.common;

import com.dev.api.FunctionalTest;
import com.dev.api.common.port.spi.MessagePublisherPort;
import com.dev.api.common.port.spi.TransactionPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** L'outbox : un message ne part qu'une fois la transaction de l'émetteur validée. */
class OutboxTest extends FunctionalTest {

    record Pinged(String id, String label) {}

    static final BlockingQueue<Pinged> RECEIVED = new LinkedBlockingQueue<>();

    @Autowired
    private MessagePublisherPort messages;

    @Autowired
    private TransactionPort transactions;

    @Test
    void a_message_leaves_only_once_the_transaction_commits() throws Exception {
        assertThatThrownBy(() -> transactions.inTransaction(() -> {
            messages.publish("test.outbox.ping", new Pinged("rolled-back", "x"));
            throw new IllegalStateException("annulée");
        })).isInstanceOf(IllegalStateException.class);

        transactions.inTransaction(() -> {
            messages.publish("test.outbox.ping", new Pinged("committed", "été"));
            return null;
        });

        assertThat(RECEIVED.poll(10, TimeUnit.SECONDS)).isEqualTo(new Pinged("committed", "été"));
        assertThat(RECEIVED.poll(2, TimeUnit.SECONDS)).isNull();
    }

    @Test
    void a_message_too_large_for_the_outbox_is_refused() {
        assertThatThrownBy(() -> messages.publish("test.outbox.ping", new Pinged("big", "x".repeat(5000))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
