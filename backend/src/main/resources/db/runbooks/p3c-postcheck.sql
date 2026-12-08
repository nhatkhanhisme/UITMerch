-- P3 PR C post-deploy check. READ ONLY, ONE statement, ONE row.
--   flyway_version             expected 61 or higher
--   type_column / contact_email_column / evidence_urls_column   1 each when V61 created them
--   orgs_total                 organizations
--   orgs_without_type          expected 0 (the column is NOT NULL DEFAULT 'OTHER')
--   orgs_official_store        organizations an admin marked OFFICIAL_STORE (expected 0 right after the release)
--   orgs_with_evidence         organizations with at least one evidence link (0 right after the release, then it grows)
--   evidence_rule_violations   expected 0: more than 5 links, or a link that is not https or is longer than 500 characters
--   types                      count per type
SELECT
    (SELECT max(version::int) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$') AS flyway_version,
    (SELECT count(*) FROM information_schema.columns WHERE table_name = 'organizations' AND column_name = 'type') AS type_column,
    (SELECT count(*) FROM information_schema.columns WHERE table_name = 'organizations' AND column_name = 'contact_email') AS contact_email_column,
    (SELECT count(*) FROM information_schema.columns WHERE table_name = 'organizations' AND column_name = 'evidence_urls') AS evidence_urls_column,
    (SELECT count(*) FROM organizations) AS orgs_total,
    (SELECT count(*) FROM organizations WHERE type IS NULL) AS orgs_without_type,
    (SELECT count(*) FROM organizations WHERE type = 'OFFICIAL_STORE') AS orgs_official_store,
    (SELECT count(*) FROM organizations WHERE jsonb_array_length(coalesce(evidence_urls, '[]'::jsonb)) > 0) AS orgs_with_evidence,
    (SELECT count(*) FROM organizations o WHERE jsonb_array_length(coalesce(o.evidence_urls, '[]'::jsonb)) > 5
        OR EXISTS (SELECT 1 FROM jsonb_array_elements_text(coalesce(o.evidence_urls, '[]'::jsonb)) AS e(url)
                   WHERE e.url !~ '^https://' OR length(e.url) > 500)) AS evidence_rule_violations,
    (SELECT coalesce(jsonb_object_agg(type, n), '{}'::jsonb) FROM (SELECT type, count(*) AS n FROM organizations GROUP BY type) t) AS types;
