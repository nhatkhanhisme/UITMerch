-- P1b pre-deploy check. READ ONLY: every statement is a SELECT. Run it on production before merging the release.
-- Expected: section 2 all zero; section 3 shows what V55 will do; section 5 lists what to look at by hand.

-- 1. Schema must already be at P1a (V54) or later.
SELECT max(version::int) AS latest_flyway_version FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$';

-- 2. The new lifecycle values must not be in use yet (P1a never wrote them). All three must be 0.
SELECT status, count(*) FROM organizations
WHERE status IN ('REJECTED', 'SUSPENDED', 'ARCHIVED') GROUP BY status;
SELECT count(*) AS must_be_zero FROM organizations WHERE status IN ('REJECTED', 'SUSPENDED', 'ARCHIVED');

-- 3. What V55 will do with the INACTIVE rows.
SELECT o.id, o.name, o.owner_id,
       (SELECT count(*) FROM orders x WHERE x.org_id = o.id)      AS orders,
       (SELECT count(*) FROM merch_items m WHERE m.org_id = o.id) AS merch_items,
       CASE WHEN EXISTS (SELECT 1 FROM orders x WHERE x.org_id = o.id)
              OR EXISTS (SELECT 1 FROM merch_items m WHERE m.org_id = o.id)
            THEN 'SUSPENDED' ELSE 'REJECTED' END AS v55_target
FROM organizations o WHERE o.status = 'INACTIVE' ORDER BY v55_target, o.name;
SELECT CASE WHEN EXISTS (SELECT 1 FROM orders x WHERE x.org_id = o.id)
              OR EXISTS (SELECT 1 FROM merch_items m WHERE m.org_id = o.id)
            THEN 'SUSPENDED' ELSE 'REJECTED' END AS v55_target, count(*)
FROM organizations o WHERE o.status = 'INACTIVE' GROUP BY 1;

-- 4. Status overview (for the before/after comparison in the runbook).
SELECT status, count(*) FROM organizations GROUP BY status ORDER BY status;

-- 5. Things to eyeball.
-- 5a. INACTIVE organizations that still have orders in flight (they become SUSPENDED and keep handling them).
SELECT o.id, o.name, count(*) AS open_orders
FROM organizations o JOIN orders x ON x.org_id = o.id
WHERE o.status = 'INACTIVE' AND x.status NOT IN ('COMPLETED', 'CANCELLED')
GROUP BY o.id, o.name;
-- 5b. ACTIVE organizations whose owner is deactivated (e.g. V46 seed locks). They stay ACTIVE: V46 is not an admin action.
SELECT o.id, o.name, u.email FROM organizations o JOIN users u ON u.id = o.owner_id
WHERE o.status = 'ACTIVE' AND NOT u.is_active;
