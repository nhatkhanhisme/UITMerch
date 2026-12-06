-- P2 PR A pre-deploy check. READ ONLY, one statement, one row. V56 creates organization_members and copies
-- organizations.owner_id into it, so the numbers below are what V56 will insert.
--   flyway_version        must be 55 or later (P1b live)
--   organizations         rows V56 will create in organization_members (one OWNER per organization)
--   distinct_owners       users that will get at least one OWNER row
--   owners_missing_user   organizations whose owner_id has no user row (the FK would fail V56; must be 0)
SELECT
    (SELECT max(version::int) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$') AS flyway_version,
    (SELECT count(*) FROM organizations) AS organizations,
    (SELECT count(DISTINCT owner_id) FROM organizations) AS distinct_owners,
    (SELECT count(*) FROM organizations o WHERE NOT EXISTS (SELECT 1 FROM users u WHERE u.id = o.owner_id)) AS owners_missing_user;
