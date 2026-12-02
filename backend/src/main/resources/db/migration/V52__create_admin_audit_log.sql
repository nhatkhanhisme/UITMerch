-- Who changed what in administrator-level operations (role changes, account activation, admin bootstrap).
-- Written in the SAME transaction as the change it describes: if the audit insert fails, the change is rolled back.
-- before_state/after_state hold only the changed attributes (role, active), never PII.
-- The application has no UPDATE/DELETE path for this table. Retention is an operator task run as the table owner.
CREATE TABLE admin_audit_log (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id     uuid,                       -- NULL = the system itself (e.g. startup bootstrap)
    action       varchar(64) NOT NULL,
    target_type  varchar(32) NOT NULL,
    target_id    uuid,
    before_state jsonb,
    after_state  jsonb,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_admin_audit_log_target ON admin_audit_log (target_type, target_id, created_at DESC);
CREATE INDEX idx_admin_audit_log_actor ON admin_audit_log (actor_id, created_at DESC);

-- Same lockdown as V48 (tables created afterwards are not covered by it).
ALTER TABLE admin_audit_log ENABLE ROW LEVEL SECURITY;
DO $$
DECLARE browser_role TEXT;
BEGIN
    FOREACH browser_role IN ARRAY ARRAY['anon', 'authenticated']
    LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = browser_role) THEN
            EXECUTE format('REVOKE ALL PRIVILEGES ON admin_audit_log FROM %I', browser_role);
        END IF;
    END LOOP;
END $$;
