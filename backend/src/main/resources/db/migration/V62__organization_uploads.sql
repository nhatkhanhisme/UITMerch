-- P3 PR E: one row per image an organization uploads, so an organization that is not ACTIVE can be limited
-- (app.storage.pending-org.max-files and max-total-bytes). Additive: the previous image does not know the table.
--   status RESERVED   the slot is taken while the file goes to storage; a reservation older than 10 minutes (a crash) stops counting
--   status CONFIRMED  the file is stored; url is its public address
CREATE TABLE organization_uploads (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    org_id      uuid NOT NULL REFERENCES organizations(id),
    uploader_id uuid NOT NULL REFERENCES users(id),
    kind        varchar(16) NOT NULL,
    status      varchar(12) NOT NULL CHECK (status IN ('RESERVED', 'CONFIRMED')),
    url         varchar(1000),
    size_bytes  bigint NOT NULL CHECK (size_bytes > 0),
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_organization_uploads_org ON organization_uploads (org_id, status, created_at);

-- Same lockdown as V48 (tables created afterwards are not covered by it).
ALTER TABLE organization_uploads ENABLE ROW LEVEL SECURITY;
DO $$
DECLARE browser_role TEXT;
BEGIN
    FOREACH browser_role IN ARRAY ARRAY['anon', 'authenticated']
    LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = browser_role) THEN
            EXECUTE format('REVOKE ALL PRIVILEGES ON organization_uploads FROM %I', browser_role);
        END IF;
    END LOOP;
END $$;
