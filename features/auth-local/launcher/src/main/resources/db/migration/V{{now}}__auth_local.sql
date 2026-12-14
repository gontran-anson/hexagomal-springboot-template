-- Outil auth-local. Une migration appliquée ne se modifie plus.
-- Aucun secret en clair : mots de passe en BCrypt, jetons de renouvellement et liens en SHA-256.

CREATE TABLE "credentials" (
    "account_id" ${uuid} PRIMARY KEY REFERENCES "accounts" ("id"),
    "password_hash" VARCHAR(100),
    "failed_attempts" ${integer} NOT NULL,
    "locked_until" ${instant},
    "totp_secret" VARCHAR(64),
    "totp_enabled" ${boolean} NOT NULL,
    "totp_last_step" ${bigint} NOT NULL,
    "recovery_codes" VARCHAR(1000),
    "created_at" ${instant},
    "updated_at" ${instant},
    "created_by" VARCHAR(255),
    "updated_by" VARCHAR(255),
    "deleted_at" ${instant}
);

CREATE TABLE "auth_sessions" (
    "id" ${uuid} PRIMARY KEY,
    "account_id" ${uuid} NOT NULL REFERENCES "accounts" ("id"),
    "refresh_hash" VARCHAR(64) NOT NULL,
    "previous_refresh_hash" VARCHAR(64),
    "started_at" ${instant} NOT NULL,
    "last_used_at" ${instant} NOT NULL,
    "expires_at" ${instant} NOT NULL,
    "ip" VARCHAR(64),
    "user_agent" VARCHAR(255),
    "created_at" ${instant},
    "updated_at" ${instant},
    "created_by" VARCHAR(255),
    "updated_by" VARCHAR(255),
    "deleted_at" ${instant}
);
CREATE INDEX "auth_sessions_refresh_idx" ON "auth_sessions" ("refresh_hash");
CREATE INDEX "auth_sessions_previous_idx" ON "auth_sessions" ("previous_refresh_hash");
CREATE INDEX "auth_sessions_account_idx" ON "auth_sessions" ("account_id");

CREATE TABLE "one_time_tokens" (
    "id" ${uuid} PRIMARY KEY,
    "account_id" ${uuid} NOT NULL REFERENCES "accounts" ("id"),
    "purpose" VARCHAR(32) NOT NULL,
    "token_hash" VARCHAR(64) NOT NULL,
    "expires_at" ${instant} NOT NULL,
    "created_at" ${instant},
    "updated_at" ${instant},
    "created_by" VARCHAR(255),
    "updated_by" VARCHAR(255),
    "deleted_at" ${instant}
);
CREATE INDEX "one_time_tokens_hash_idx" ON "one_time_tokens" ("token_hash");
CREATE INDEX "one_time_tokens_account_idx" ON "one_time_tokens" ("account_id");
