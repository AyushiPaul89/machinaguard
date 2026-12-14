-- V6: Audit trail and AI assistant conversations.

CREATE TABLE audit_logs (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID        NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    actor_user_id    UUID        REFERENCES users (id) ON DELETE SET NULL,
    action           VARCHAR(60) NOT NULL,
    entity_type      VARCHAR(60),
    entity_id        UUID,
    before_state     JSONB,
    after_state      JSONB,
    ip_address       INET,
    user_agent       VARCHAR(255),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_audit_logs_org_created ON audit_logs (organization_id, created_at DESC);
CREATE INDEX ix_audit_logs_entity ON audit_logs (entity_type, entity_id);

COMMENT ON COLUMN audit_logs.actor_user_id IS
    'NULL for system-generated actions such as scheduled scoring.';

-- ------------------------------------------------------------ ai_conversations
CREATE TABLE ai_conversations (
    id               UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    user_id          UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    machine_id       UUID         REFERENCES machines (id) ON DELETE SET NULL,
    title            VARCHAR(200),
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ
);

CREATE INDEX ix_ai_conversations_user ON ai_conversations (user_id, created_at DESC);

COMMENT ON TABLE ai_conversations IS
    'Conversations are personal. No user reads another user''s conversation, admins included.';

CREATE TABLE ai_messages (
    id                UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id   UUID        NOT NULL REFERENCES ai_conversations (id) ON DELETE CASCADE,
    role              VARCHAR(20) NOT NULL,
    content           TEXT        NOT NULL,
    context_snapshot  JSONB,
    model             VARCHAR(60),
    tokens_in         INTEGER,
    tokens_out        INTEGER,
    latency_ms        INTEGER,
    validation_flags  JSONB,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_ai_messages_role CHECK (role IN ('USER', 'ASSISTANT', 'SYSTEM'))
);

CREATE INDEX ix_ai_messages_conversation ON ai_messages (conversation_id, created_at);

COMMENT ON COLUMN ai_messages.context_snapshot IS
    'Exactly what was given to the model. Lets any answer be replayed against the data it actually saw.';
COMMENT ON COLUMN ai_messages.validation_flags IS
    'Numbers in the response that could not be matched to the context pack.';
