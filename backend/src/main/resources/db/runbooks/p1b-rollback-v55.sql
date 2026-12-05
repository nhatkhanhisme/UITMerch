-- P1b data rollback: put organizations migrated by V55 back to INACTIVE (the only status P1a understands).
-- Run it AFTER redeploying the P1a image and BEFORE letting admins touch organizations again.
-- It only reverts an organization whose LATEST history row is the V55 row and whose status still matches it, so
-- an organization an admin has changed since the migration is left alone (restore the snapshot for those).
-- History is append-only: it adds a ROLLBACK_V55 row instead of deleting the migration row.
WITH latest AS (
    SELECT DISTINCT ON (org_id) org_id, from_status, to_status, source, created_at
    FROM organization_status_history
    ORDER BY org_id, created_at DESC, id
), eligible AS (
    SELECT l.org_id, l.to_status
    FROM latest l JOIN organizations o ON o.id = l.org_id
    WHERE l.source = 'MIGRATION' AND l.from_status = 'INACTIVE'
      AND o.status = l.to_status AND o.status_changed_at = l.created_at
), reverted AS (
    UPDATE organizations o
    SET status = 'INACTIVE', status_reason = NULL, status_changed_at = now(), version = o.version + 1, updated_at = now()
    FROM eligible e
    WHERE o.id = e.org_id
    RETURNING o.id, e.to_status
)
INSERT INTO organization_status_history (org_id, from_status, to_status, reason, source, actor_id)
SELECT id, to_status, 'INACTIVE', 'ROLLBACK_V55', 'MIGRATION', NULL FROM reverted;
