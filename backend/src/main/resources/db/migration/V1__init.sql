-- ProjectFlow baseline schema (PostgreSQL 17)

-- ---------- Identity and RBAC ----------
CREATE TABLE users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email         TEXT        NOT NULL,
    password_hash TEXT        NOT NULL,
    display_name  TEXT        NOT NULL,
    enabled       BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));

CREATE TABLE roles (
    name        TEXT PRIMARY KEY,
    description TEXT NOT NULL
);
INSERT INTO roles (name, description) VALUES
    ('OWNER',  'Full control, including deleting the workspace'),
    ('ADMIN',  'Manage members and workflows'),
    ('MEMBER', 'Create and execute tasks'),
    ('VIEWER', 'Read only');

CREATE TABLE workspaces (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name       TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE memberships (
    workspace_id UUID        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    user_id      UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_name    TEXT        NOT NULL REFERENCES roles (name),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (workspace_id, user_id)
);
CREATE INDEX ix_memberships_user ON memberships (user_id);

-- Only a hash of each refresh token is stored.
CREATE TABLE refresh_tokens (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id  UUID        NOT NULL,
    token_hash TEXT        NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_refresh_user   ON refresh_tokens (user_id);
CREATE INDEX ix_refresh_family ON refresh_tokens (family_id);

-- ---------- Workflows and DAG ----------
CREATE TABLE workflows (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workspace_id UUID        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name         TEXT        NOT NULL,
    status       TEXT        NOT NULL DEFAULT 'DRAFT'
                 CHECK (status IN ('DRAFT', 'ACTIVE', 'COMPLETED', 'ARCHIVED')),
    version      BIGINT      NOT NULL DEFAULT 0,
    created_by   UUID        NOT NULL REFERENCES users (id),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_workflows_workspace ON workflows (workspace_id, updated_at DESC);

CREATE TABLE task_nodes (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    workflow_id UUID        NOT NULL REFERENCES workflows (id) ON DELETE CASCADE,
    title       TEXT        NOT NULL,
    description TEXT,
    status      TEXT        NOT NULL DEFAULT 'READY'
                CHECK (status IN ('BLOCKED', 'READY', 'IN_PROGRESS',
                                  'COMPLETED', 'FAILED', 'CANCELLED')),
    priority    SMALLINT    NOT NULL DEFAULT 0,
    assignee_id UUID        REFERENCES users (id) ON DELETE SET NULL,
    version     BIGINT      NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- target for the composite foreign keys on edges
    UNIQUE (workflow_id, id)
);
CREATE INDEX ix_tasks_workflow_status ON task_nodes (workflow_id, status);
CREATE INDEX ix_tasks_ready ON task_nodes (workflow_id, priority DESC, created_at)
    WHERE status = 'READY';
CREATE INDEX ix_tasks_assignee ON task_nodes (assignee_id, status)
    WHERE assignee_id IS NOT NULL;

-- predecessor must complete before successor can start
CREATE TABLE dependency_edges (
    workflow_id    UUID        NOT NULL REFERENCES workflows (id) ON DELETE CASCADE,
    predecessor_id UUID        NOT NULL,
    successor_id   UUID        NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (predecessor_id, successor_id),
    CHECK (predecessor_id <> successor_id),
    -- both ends must belong to the same workflow
    FOREIGN KEY (workflow_id, predecessor_id)
        REFERENCES task_nodes (workflow_id, id) ON DELETE CASCADE,
    FOREIGN KEY (workflow_id, successor_id)
        REFERENCES task_nodes (workflow_id, id) ON DELETE CASCADE
);
-- The PK serves "who depends on X"; this serves "what does X depend on".
CREATE INDEX ix_edges_successor ON dependency_edges (successor_id, predecessor_id);
CREATE INDEX ix_edges_workflow  ON dependency_edges (workflow_id);

-- Cycle safety. The application checks first for a friendly error;
-- this trigger is the guarantee, including under concurrent writes.
CREATE FUNCTION guard_dependency_edge() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        RAISE EXCEPTION 'edges are immutable: delete and insert instead';
    END IF;

    -- A fixed snapshot would hide edges committed while we waited for the lock.
    IF current_setting('transaction_isolation') = 'repeatable read' THEN
        RAISE EXCEPTION 'insert edges under READ COMMITTED or SERIALIZABLE';
    END IF;

    -- One graph writer per workflow until commit.
    PERFORM pg_advisory_xact_lock(hashtextextended(NEW.workflow_id::text, 0));

    -- Adding P -> S creates a cycle if S already reaches P.
    IF EXISTS (
        WITH RECURSIVE reach (id) AS (
            SELECT NEW.successor_id
            UNION
            SELECT e.successor_id
            FROM dependency_edges e
            JOIN reach r ON e.predecessor_id = r.id
        )
        SELECT 1 FROM reach WHERE id = NEW.predecessor_id
    ) THEN
        RAISE EXCEPTION 'dependency would create a cycle'
            USING ERRCODE = 'check_violation',
                  CONSTRAINT = 'dependency_edges_acyclic';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_guard_dependency_edge
    BEFORE INSERT OR UPDATE ON dependency_edges
    FOR EACH ROW EXECUTE FUNCTION guard_dependency_edge();

-- ---------- Audit log (append-only) ----------
-- No foreign keys to workflows or tasks, so history outlives them.
CREATE TABLE audit_log (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    workspace_id UUID        NOT NULL,
    workflow_id  UUID,
    task_id      UUID,
    actor_id     UUID        REFERENCES users (id),
    action       TEXT        NOT NULL,
    from_status  TEXT,
    to_status    TEXT,
    details      JSONB       NOT NULL DEFAULT '{}',
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_audit_workflow  ON audit_log (workflow_id, id DESC);
CREATE INDEX ix_audit_task      ON audit_log (task_id, id DESC) WHERE task_id IS NOT NULL;
CREATE INDEX ix_audit_workspace ON audit_log (workspace_id, id DESC);

CREATE FUNCTION reject_audit_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only';
END;
$$;
CREATE TRIGGER trg_audit_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION reject_audit_change();

-- ---------- Idempotency ----------
-- Inserted in the same transaction as the business write.
CREATE TABLE idempotency_keys (
    user_id         UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    idem_key        TEXT        NOT NULL CHECK (length(idem_key) BETWEEN 8 AND 128),
    request_hash    TEXT        NOT NULL,  -- method + path + body
    response_status INTEGER,
    response_body   JSONB,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at      TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (user_id, idem_key)
);
CREATE INDEX ix_idempotency_expiry ON idempotency_keys (expires_at);
