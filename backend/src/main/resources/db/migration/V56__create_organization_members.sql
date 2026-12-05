-- P2 PR A: who belongs to an organization. Nothing reads this table yet; the application writes an OWNER row next to
-- organizations.owner_id (dual write) and the access gates keep using owner_id until the next PRs.
CREATE TYPE organization_member_role AS ENUM ('OWNER', 'MANAGER');

CREATE TABLE organization_members (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    org_id     uuid NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    user_id    uuid NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    role       organization_member_role NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_organization_members_org_user UNIQUE (org_id, user_id)
);
CREATE INDEX idx_organization_members_user ON organization_members (user_id);

-- Every existing organization gets its owner as OWNER. Idempotent (a re-run adds nothing).
INSERT INTO organization_members (org_id, user_id, role, created_at)
SELECT id, owner_id, 'OWNER', COALESCE(created_at, now()) FROM organizations
ON CONFLICT (org_id, user_id) DO NOTHING;

-- Same lockdown as V48/V54 (tables created afterwards are not covered by it).
ALTER TABLE organization_members ENABLE ROW LEVEL SECURITY;
DO $$
DECLARE browser_role TEXT;
BEGIN
    FOREACH browser_role IN ARRAY ARRAY['anon', 'authenticated']
    LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = browser_role) THEN
            EXECUTE format('REVOKE ALL PRIVILEGES ON organization_members FROM %I', browser_role);
        END IF;
    END LOOP;
END $$;
