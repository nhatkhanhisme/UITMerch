-- P2 PR C post-deploy check. READ ONLY, one statement, one row. Every "must be 0" column must be 0.
--   flyway_version               59 or later (V57, V58, V59 applied)
--   organizations_total          all organizations (compare with the pre-check)
--   missing_slug_or_name         organizations without slug or name_normalized (must be 0)
--   duplicate_slugs              slugs used by more than one organization (must be 0)
--   live_name_conflicts          groups of 2+ ACTIVE/SUSPENDED organizations with the same name_normalized (must be 0)
--   numbered_slugs               slugs ending in -2, -3, ... (expected 0 when the pre-check showed name_groups_any_status = 0)
SELECT
    (SELECT max(version::int) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$') AS flyway_version,
    (SELECT count(*) FROM organizations) AS organizations_total,
    (SELECT count(*) FROM organizations WHERE slug IS NULL OR name_normalized IS NULL) AS missing_slug_or_name,
    (SELECT count(*) FROM (SELECT slug FROM organizations GROUP BY slug HAVING count(*) > 1) d) AS duplicate_slugs,
    (SELECT count(*) FROM (SELECT name_normalized FROM organizations WHERE status IN ('ACTIVE', 'SUSPENDED')
                           GROUP BY name_normalized HAVING count(*) > 1) d) AS live_name_conflicts,
    (SELECT count(*) FROM organizations WHERE slug ~ '-[0-9]+$') AS numbered_slugs;
