-- V1: Tenancy and identity.
--
-- Design notes:
--   * UUID primary keys for business entities. They prevent the "increment the
--     id in the URL" enumeration leak and allow client-side id generation.
--   * TIMESTAMPTZ everywhere, always stored UTC. Factories carry a timezone
--     column for display only.
--   * Status/role columns are VARCHAR + CHECK rather than native PG enums.
--     Native enums cannot have values removed and ALTER TYPE is awkward inside
--     a transactional migration; a CHECK constraint is trivially altered.

CREATE EXTENSION IF NOT EXISTS pgcrypto;  -- gen_random_uuid()
CREATE EXTENSION IF NOT EXISTS citext;    -- case-insensitive email

-- ---------------------------------------------------------------- organizations
CREATE TABLE organizations (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    name        VARCHAR(120) NOT NULL,
    slug        VARCHAR(60)  NOT NULL,
    industry    VARCHAR(60),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ,
    CONSTRAINT uq_organizations_slug UNIQUE (slug),
    CONSTRAINT ck_organizations_slug_format CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$')
);

COMMENT ON TABLE organizations IS 'Tenant root. Every tenant-scoped table carries organization_id.';

-- ------------------------------------------------------------------- factories
CREATE TABLE factories (
    id               UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    name             VARCHAR(120) NOT NULL,
    code             VARCHAR(30)  NOT NULL,
    timezone         VARCHAR(64)  NOT NULL DEFAULT 'Asia/Kolkata',
    address          TEXT,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ,
    CONSTRAINT uq_factories_org_code UNIQUE (organization_id, code)
);

CREATE INDEX ix_factories_organization ON factories (organization_id);

-- ----------------------------------------------------------------------- users
CREATE TABLE users (
    id                  UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id     UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    email               CITEXT       NOT NULL,
    password_hash       VARCHAR(100) NOT NULL,
    full_name           VARCHAR(120) NOT NULL,
    role                VARCHAR(30)  NOT NULL,
    status              VARCHAR(20)  NOT NULL DEFAULT 'INVITED',
    default_factory_id  UUID         REFERENCES factories (id) ON DELETE SET NULL,
    last_login_at       TIMESTAMPTZ,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ,
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT ck_users_role CHECK (role IN (
        'ADMIN', 'PLANT_MANAGER', 'MAINTENANCE_MANAGER', 'TECHNICIAN')),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'INVITED', 'DISABLED'))
);

CREATE INDEX ix_users_org_role ON users (organization_id, role);

COMMENT ON COLUMN users.email IS 'CITEXT: logins are case-insensitive, uniqueness is global across tenants.';
COMMENT ON COLUMN users.password_hash IS 'BCrypt. Never store or log the plaintext.';

-- -------------------------------------------------------------- refresh_tokens
-- Only the SHA-256 hash of the token is stored. A database leak must not yield
-- usable refresh tokens. Rotation: using a token revokes it and issues a
-- successor via replaced_by; presenting an already-used token is treated as
-- theft and revokes the whole chain.
CREATE TABLE refresh_tokens (
    id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    token_hash   CHAR(64)    NOT NULL,
    expires_at   TIMESTAMPTZ NOT NULL,
    revoked_at   TIMESTAMPTZ,
    replaced_by  UUID        REFERENCES refresh_tokens (id) ON DELETE SET NULL,
    user_agent   VARCHAR(255),
    ip_address   INET,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);

CREATE INDEX ix_refresh_tokens_user ON refresh_tokens (user_id);
CREATE INDEX ix_refresh_tokens_expiry ON refresh_tokens (expires_at) WHERE revoked_at IS NULL;
