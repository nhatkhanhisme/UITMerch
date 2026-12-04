-- P1a: optimistic locking, the reason/time of the current status, and an append-only status history.
-- Needs V53 committed first (it adds the enum values the history may reference).
ALTER TABLE organizations ADD COLUMN version           bigint      NOT NULL DEFAULT 0;
ALTER TABLE organizations ADD COLUMN status_reason     varchar(500);
ALTER TABLE organizations ADD COLUMN status_changed_at timestamptz;

UPDATE organizations SET status_changed_at = COALESCE(updated_at, created_at, now());
ALTER TABLE organizations ALTER COLUMN status_changed_at SET DEFAULT now();
ALTER TABLE organizations ALTER COLUMN status_changed_at SET NOT NULL;

-- history is the source of truth for "who moved this organization and why"; organizations.status_* is the cached latest.
CREATE TABLE organization_status_history (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    org_id      uuid NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    from_status organization_status,                  -- NULL = creation
    to_status   organization_status NOT NULL,
    reason      varchar(500),
    source      varchar(20) NOT NULL DEFAULT 'API'
                CHECK (source IN ('API', 'LEGACY_API', 'SYSTEM', 'MIGRATION')),
    actor_id    uuid REFERENCES users(id) ON DELETE SET NULL,   -- NULL = the system itself
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_org_status_history_org ON organization_status_history (org_id, created_at DESC);

-- One baseline row per existing organization so every organization has a history from day one.
INSERT INTO organization_status_history (org_id, from_status, to_status, reason, source, actor_id, created_at)
SELECT id, NULL, status, 'BASELINE', 'SYSTEM', NULL, status_changed_at FROM organizations;

-- Same lockdown as V48 (tables created afterwards are not covered by it).
ALTER TABLE organization_status_history ENABLE ROW LEVEL SECURITY;
DO $$
DECLARE browser_role TEXT;
BEGIN
    FOREACH browser_role IN ARRAY ARRAY['anon', 'authenticated']
    LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = browser_role) THEN
            EXECUTE format('REVOKE ALL PRIVILEGES ON organization_status_history FROM %I', browser_role);
        END IF;
    END LOOP;
END $$;
