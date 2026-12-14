package com.dev.api.common.adapter.messaging;

/** Livraison d'un message déjà en JSON, appelée par l'{@link Outbox} : en mémoire ou RabbitMQ selon le driver. */
interface MessageSender {

    /** Lève une exception si le message n'est pas pris en charge : l'outbox le retentera. */
    void send(String topic, String json);
}
