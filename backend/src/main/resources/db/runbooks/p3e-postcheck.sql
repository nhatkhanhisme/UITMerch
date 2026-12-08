-- P3 PR E post-deploy check. READ ONLY, ONE statement, ONE row.
--   flyway_version             expected 62 or higher
--   uploads_table              1 when V62 created organization_uploads
--   uploads_confirmed          images recorded since the release (grows with use; 0 right after)
--   uploads_reserved           slots held right now by running uploads (normally 0)
--   uploads_reserved_stale     reservations older than 10 minutes, i.e. uploads that crashed; they no longer count (normally 0)
--   orgs_not_active_over_limit organizations that are not ACTIVE and hold more than 10 recorded files (expected 0)
SELECT
    (SELECT max(version::int) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$') AS flyway_version,
    (SELECT count(*) FROM information_schema.tables WHERE table_name = 'organization_uploads') AS uploads_table,
    (SELECT count(*) FROM organization_uploads WHERE status = 'CONFIRMED') AS uploads_confirmed,
    (SELECT count(*) FROM organization_uploads WHERE status = 'RESERVED') AS uploads_reserved,
    (SELECT count(*) FROM organization_uploads WHERE status = 'RESERVED' AND created_at < now() - interval '10 minutes') AS uploads_reserved_stale,
    (SELECT count(*) FROM (SELECT u.org_id FROM organization_uploads u JOIN organizations o ON o.id = u.org_id
        WHERE o.status <> 'ACTIVE' GROUP BY u.org_id HAVING count(*) > 10) over_limit) AS orgs_not_active_over_limit;
