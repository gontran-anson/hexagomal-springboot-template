package com.dev.api.common;

import com.dev.api.common.port.api.MessageHandler;
import org.springframework.stereotype.Component;

/**
 * Abonné de {@link OutboxTest}, présent dans tous les contextes Spring des tests (classe à part, trouvée par le scan) :
 * les tests partagent la base H2, donc l'outbox de n'importe quel contexte peut livrer le message.
 */
@Component
class OutboxTestHandler implements MessageHandler<OutboxTest.Pinged> {

    public String topic() { return "test.outbox.ping"; }

    public Class<OutboxTest.Pinged> type() { return OutboxTest.Pinged.class; }

    public void handle(OutboxTest.Pinged message) { OutboxTest.RECEIVED.add(message); }
}
