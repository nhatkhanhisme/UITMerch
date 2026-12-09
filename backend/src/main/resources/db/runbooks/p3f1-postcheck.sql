-- P3 PR F1 post-deploy check. READ ONLY, ONE statement, ONE row.
--   flyway_version                     expected 65 or higher
--   dedupe_key_column / last_error_column / status_history_column   1 each when V64 and V65 created them
--   jobs_pending / jobs_dead           waiting jobs / given-up jobs. jobs_dead is 104 before the release and falls to 0 within
--                                      an hour after it (the cleanup now runs hourly and at startup and removes DEAD jobs older than 14 days)
--   org_notice_jobs_open               ORG_NOTICE jobs still waiting (normally 0 a few seconds after a status change)
--   org_notice_jobs_dead               ORG_NOTICE jobs that failed 5 times (expected 0); last_error says which exception
--   org_notices_in_app                 in-app organization notices written (grows with use)
--   changes_without_notice             status changes made after V64 was applied (source API, LEGACY_API or SYSTEM) that never queued their notice (expected 0)
SELECT
    (SELECT max(version::int) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$') AS flyway_version,
    (SELECT count(*) FROM information_schema.columns WHERE table_name = 'background_jobs' AND column_name = 'dedupe_key') AS dedupe_key_column,
    (SELECT count(*) FROM information_schema.columns WHERE table_name = 'background_jobs' AND column_name = 'last_error') AS last_error_column,
    (SELECT count(*) FROM information_schema.columns WHERE table_name = 'notifications' AND column_name = 'status_history_id') AS status_history_column,
    (SELECT count(*) FROM background_jobs WHERE state IN ('PENDING', 'PROCESSING')) AS jobs_pending,
    (SELECT count(*) FROM background_jobs WHERE state = 'DEAD') AS jobs_dead,
    (SELECT count(*) FROM background_jobs WHERE kind = 'ORG_NOTICE' AND state IN ('PENDING', 'PROCESSING')) AS org_notice_jobs_open,
    (SELECT count(*) FROM background_jobs WHERE kind = 'ORG_NOTICE' AND state = 'DEAD') AS org_notice_jobs_dead,
    (SELECT count(*) FROM notifications WHERE status_history_id IS NOT NULL) AS org_notices_in_app,
    (SELECT count(*) FROM organization_status_history h
      WHERE h.source IN ('API', 'LEGACY_API', 'SYSTEM')
        AND h.created_at > (SELECT installed_on FROM flyway_schema_history WHERE version = '64' AND success)
        AND NOT EXISTS (SELECT 1 FROM background_jobs j WHERE j.dedupe_key = 'ORG_NOTICE:' || h.id::text)) AS changes_without_notice;
