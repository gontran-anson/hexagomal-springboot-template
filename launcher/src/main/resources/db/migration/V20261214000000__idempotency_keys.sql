-- Socle : requêtes reçues avec l'en-tête Idempotency-Key et leur réponse, gardées 24 h (IdempotencyFilter).
CREATE TABLE "idempotency_keys" (
    "id" VARCHAR(64) PRIMARY KEY,
    "fingerprint" VARCHAR(64) NOT NULL,
    "created_at" ${instant} NOT NULL,
    "status" ${integer},
    "content_type" VARCHAR(255),
    "location" VARCHAR(2048),
    "etag" VARCHAR(255),
    "body" ${text}
);
CREATE INDEX "idempotency_keys_created_at_idx" ON "idempotency_keys" ("created_at");
