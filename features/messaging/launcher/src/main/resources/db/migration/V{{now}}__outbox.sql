-- Outil messages (./hexa feature:add messaging) : messages publiés, en attente d'envoi par l'outbox.
-- Une ligne vit le temps d'une livraison : écrite avec la transaction métier, supprimée une fois envoyée.
CREATE TABLE "outbox_messages" (
    "id" ${uuid} PRIMARY KEY,
    "topic" VARCHAR(255) NOT NULL,
    "payload" VARCHAR(4000) NOT NULL,
    "created_at" ${instant} NOT NULL,
    "claimed_until" ${instant}
);
CREATE INDEX "outbox_messages_created_at_idx" ON "outbox_messages" ("created_at");
