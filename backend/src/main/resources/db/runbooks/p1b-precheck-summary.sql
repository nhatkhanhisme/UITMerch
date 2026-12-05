-- P1b pre-deploy summary: ONE read-only SELECT that returns ONE row (the Supabase SQL editor shows only the last
-- statement). The per-organization detail is in p1b-precheck.sql.
--   latest_flyway_version       must be 54 or later
--   must_be_zero                REJECTED + SUSPENDED + ARCHIVED rows; must be 0
--   v55_to_suspended/_rejected  what V55 will do with the INACTIVE rows (any order or merch -> SUSPENDED)
--   inactive_with_open_orders   INACTIVE organizations with an order that is not COMPLETED/CANCELLED
--   active_with_inactive_owner  ACTIVE organizations whose owner is deactivated (they stay ACTIVE, V46 is not an admin action)
--   status_overview             status -> count, for the before/after comparison
SELECT
    (SELECT max(version::int) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$') AS latest_flyway_version,
    (SELECT count(*) FROM organizations WHERE status IN ('REJECTED', 'SUSPENDED', 'ARCHIVED')) AS must_be_zero,
    (SELECT count(*) FROM organizations o WHERE o.status = 'INACTIVE'
        AND (EXISTS (SELECT 1 FROM orders x WHERE x.org_id = o.id) OR EXISTS (SELECT 1 FROM merch_items m WHERE m.org_id = o.id))) AS v55_to_suspended,
    (SELECT count(*) FROM organizations o WHERE o.status = 'INACTIVE'
        AND NOT EXISTS (SELECT 1 FROM orders x WHERE x.org_id = o.id) AND NOT EXISTS (SELECT 1 FROM merch_items m WHERE m.org_id = o.id)) AS v55_to_rejected,
    (SELECT count(*) FROM organizations o WHERE o.status = 'INACTIVE'
        AND EXISTS (SELECT 1 FROM orders x WHERE x.org_id = o.id AND x.status NOT IN ('COMPLETED', 'CANCELLED'))) AS inactive_with_open_orders,
    (SELECT count(*) FROM organizations o JOIN users u ON u.id = o.owner_id WHERE o.status = 'ACTIVE' AND NOT u.is_active) AS active_with_inactive_owner,
    (SELECT COALESCE(jsonb_object_agg(status, n), '{}'::jsonb)
       FROM (SELECT status::text AS status, count(*) AS n FROM organizations GROUP BY status) s) AS status_overview;
