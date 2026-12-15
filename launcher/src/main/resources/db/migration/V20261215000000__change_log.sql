-- Socle : journal des modifications des entités @Journaled (ChangeLog). Une ligne par écriture, jamais effacée.
CREATE TABLE "change_log" (
    "id" ${uuid} PRIMARY KEY,
    "entity" VARCHAR(255) NOT NULL,
    "entity_id" VARCHAR(255) NOT NULL,
    "action" VARCHAR(16) NOT NULL,
    "changes" ${text},
    "changed_by" VARCHAR(255),
    "changed_at" ${instant} NOT NULL
);
CREATE INDEX "change_log_entity_idx" ON "change_log" ("entity", "entity_id");
