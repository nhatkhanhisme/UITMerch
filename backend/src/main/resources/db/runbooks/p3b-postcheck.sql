-- P3 PR B post-deploy check. READ ONLY, ONE statement, ONE row.
--   flyway_version                    expected 60 or higher
--   registration_id_column            1 when V60 created users.registration_id
--   verified_with_registration_id     expected 0: verifying clears the id (a verified account keeps none)
--   unverified_total                  accounts waiting for their code
--   unverified_with_registration_id   of those, the ones that have an id (new registrations and accounts that tried to log in)
--   unverified_admins                 unverified ADMIN accounts; registration never overwrites them (expected 0)
SELECT
    (SELECT max(version::int) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$') AS flyway_version,
    (SELECT count(*) FROM information_schema.columns WHERE table_name = 'users' AND column_name = 'registration_id') AS registration_id_column,
    (SELECT count(*) FROM users WHERE is_verified AND registration_id IS NOT NULL) AS verified_with_registration_id,
    (SELECT count(*) FROM users WHERE NOT is_verified) AS unverified_total,
    (SELECT count(*) FROM users WHERE NOT is_verified AND registration_id IS NOT NULL) AS unverified_with_registration_id,
    (SELECT count(*) FROM users WHERE NOT is_verified AND role = 'ADMIN') AS unverified_admins;
