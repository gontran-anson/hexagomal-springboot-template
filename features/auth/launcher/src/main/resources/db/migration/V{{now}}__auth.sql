-- Outil auth (./hexa feature:add auth-local | auth-keycloak). Une migration appliquée ne se modifie plus.
-- Rôles = droits élémentaires « ressource:action », fixés ici et par les modules verrouillés par rôle ;
-- profils = groupes de rôles, modifiables par l'API (/profiles) ; un compte a des profils, plus des rôles
-- ajoutés ou retirés (account_role_overrides). Les tables de liaison suivent leur propriétaire (pas de deleted_at).

CREATE TABLE "roles" (
    "code" VARCHAR(100) PRIMARY KEY,
    "description" VARCHAR(255),
    "created_at" ${instant},
    "updated_at" ${instant},
    "created_by" VARCHAR(255),
    "updated_by" VARCHAR(255),
    "deleted_at" ${instant}
);

CREATE TABLE "profiles" (
    "code" VARCHAR(64) PRIMARY KEY,
    "name" VARCHAR(255) NOT NULL,
    "version" ${bigint} DEFAULT 0 NOT NULL,
    "created_at" ${instant},
    "updated_at" ${instant},
    "created_by" VARCHAR(255),
    "updated_by" VARCHAR(255),
    "deleted_at" ${instant}
);

CREATE TABLE "profile_roles" (
    "profile_code" VARCHAR(64) NOT NULL REFERENCES "profiles" ("code"),
    "role_code" VARCHAR(100) NOT NULL REFERENCES "roles" ("code"),
    PRIMARY KEY ("profile_code", "role_code")
);

CREATE TABLE "accounts" (
    "id" ${uuid} PRIMARY KEY,
    "email" VARCHAR(320) NOT NULL,
    "display_name" VARCHAR(255),
    "status" VARCHAR(16) NOT NULL,
    "external_id" VARCHAR(255),
    "email_verified" ${boolean} NOT NULL,
    "version" ${bigint} DEFAULT 0 NOT NULL,
    "created_at" ${instant},
    "updated_at" ${instant},
    "created_by" VARCHAR(255),
    "updated_by" VARCHAR(255),
    "deleted_at" ${instant}
);
-- E-mail unique parmi les comptes non supprimés : vérifié par AccountService (un index partiel n'existe pas partout).
CREATE INDEX "accounts_email_idx" ON "accounts" ("email");
CREATE INDEX "accounts_external_id_idx" ON "accounts" ("external_id");

CREATE TABLE "account_profiles" (
    "account_id" ${uuid} NOT NULL REFERENCES "accounts" ("id"),
    "profile_code" VARCHAR(64) NOT NULL REFERENCES "profiles" ("code"),
    PRIMARY KEY ("account_id", "profile_code")
);

CREATE TABLE "account_role_overrides" (
    "account_id" ${uuid} NOT NULL REFERENCES "accounts" ("id"),
    "role_code" VARCHAR(100) NOT NULL REFERENCES "roles" ("code"),
    "mode" VARCHAR(8) NOT NULL,
    PRIMARY KEY ("account_id", "role_code")
);

INSERT INTO "roles" ("code", "description") VALUES ('account:read', 'Lire les comptes');
INSERT INTO "roles" ("code", "description") VALUES ('account:write', 'Créer, modifier, désactiver, supprimer des comptes et changer leurs accès');
INSERT INTO "roles" ("code", "description") VALUES ('access:read', 'Lire les profils et les rôles');
INSERT INTO "roles" ("code", "description") VALUES ('access:write', 'Créer, modifier, supprimer des profils');
INSERT INTO "roles" ("code", "description") VALUES ('audit:read', 'Lire le journal des modifications');

INSERT INTO "profiles" ("code", "name") VALUES ('admin', 'Administrateur');
INSERT INTO "profiles" ("code", "name") VALUES ('user', 'Utilisateur');
INSERT INTO "profile_roles" ("profile_code", "role_code") VALUES ('admin', 'account:read');
INSERT INTO "profile_roles" ("profile_code", "role_code") VALUES ('admin', 'account:write');
INSERT INTO "profile_roles" ("profile_code", "role_code") VALUES ('admin', 'access:read');
INSERT INTO "profile_roles" ("profile_code", "role_code") VALUES ('admin', 'access:write');
INSERT INTO "profile_roles" ("profile_code", "role_code") VALUES ('admin', 'audit:read');
