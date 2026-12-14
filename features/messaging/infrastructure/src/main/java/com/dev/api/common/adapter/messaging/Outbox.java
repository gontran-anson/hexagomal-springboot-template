package com.dev.api.common.adapter.messaging;

import com.dev.api.common.port.spi.MessagePublisherPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;

/**
 * {@link MessagePublisherPort} transactionnel (« outbox ») : {@link #publish} écrit le message dans la table
 * {@code outbox_messages}, <b>dans la transaction de l'appelant</b> ; {@link #relay} l'envoie ensuite par le driver
 * ({@link MessageSender}) puis le supprime. Une transaction annulée n'envoie donc rien, une validée envoie toujours.
 *
 * Livraison « au moins une fois » : un arrêt entre l'envoi et la suppression renvoie le message ; les handlers
 * doivent supporter un doublon. Plusieurs instances se partagent la table : chaque message est réservé
 * ({@code claimed_until}) avant l'envoi, et repris par une autre instance si la réservation expire.
 */
public final class Outbox implements MessagePublisherPort {

    /** Taille maximale du JSON d'un message (colonne VARCHAR(4000), portable sur toutes les bases). */
    static final int MAX_PAYLOAD = 4000;
    private static final int BATCH = 100;
    private static final Duration HOLD = Duration.ofMinutes(1);
    private static final Logger log = LoggerFactory.getLogger(Outbox.class);

    private final OutboxSpringDataRepository messages;
    private final MessageSender sender;
    /** JSON en ASCII pur (accents échappés en é) : la colonne VARCHAR compte des octets sur Oracle et SQL Server. */
    private final ObjectWriter json;

    Outbox(OutboxSpringDataRepository messages, MessageSender sender, JsonMapper json) {
        this.messages = messages;
        this.sender = sender;
        this.json = json.writer().with(JsonWriteFeature.ESCAPE_NON_ASCII);
    }

    @Override
    public void publish(String topic, Object message) {
        String payload = json.writeValueAsString(message);
        if (payload.length() > MAX_PAYLOAD) {
            throw new IllegalArgumentException("Message on '" + topic + "' exceeds " + MAX_PAYLOAD
                    + " JSON characters: publish an identifier, not the whole object");
        }
        messages.save(new OutboxMessageEntity(topic, payload, Instant.now()));
    }

    /** Envoie les messages en attente, les plus anciens d'abord ; s'arrête à la première panne du broker. */
    @Scheduled(fixedDelayString = "${app.messaging.outbox.interval:1s}")
    public void relay() {
        Instant now = Instant.now();
        for (OutboxMessageEntity m : messages.pending(now, PageRequest.of(0, BATCH))) {
            if (messages.claim(m.id(), now, now.plus(HOLD)) == 0) continue;
            try {
                sender.send(m.topic(), m.payload());
            } catch (RuntimeException e) {
                log.warn("Outbox: sending to '{}' failed, retrying in {}", m.topic(), HOLD, e);
                return;
            }
            messages.deleteById(m.id());
        }
    }
}
