-- P2 pre-deploy checks. READ ONLY.
-- The name rule of P2 (unique among ACTIVE and SUSPENDED organizations) is checked with an SQL APPROXIMATION of the Java
-- NameNormalizer (NFC, lower case, Vietnamese letters without diacritics, "đ" -> "d", whitespace collapsed). The Java
-- code is the source of truth: a name this query does not flag can still collide in Java (rare, e.g. other scripts).
-- ONE statement, ONE row (the Supabase SQL editor shows only the last statement). Details: p2-precheck.sql.
--   owners_over_max_owned        users owning more than 5 organizations in PENDING/ACTIVE/SUSPENDED (grandfathered, never blocked)
--   max_owned_found              the highest such count
--   owners_with_many_pending     users owning more than 1 PENDING organization (grandfathered)
--   name_conflicts_live          groups of 2+ ACTIVE/SUSPENDED organizations with the same normalized name (V58 would ABORT: must be 0)
--   name_groups_any_status       groups of 2+ organizations (any status) with the same normalized name (slugs get -2, -3 suffixes)
--   orgs_without_name            organizations whose name is blank (normalizes to an empty slug)
--   active_with_inactive_owner   ACTIVE organizations whose owner is deactivated
WITH n AS (
    SELECT o.id, o.owner_id, o.status, regexp_replace(translate(lower(btrim(normalize(o.name, NFC))), 'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ', 'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd'), '[\s\u00a0]+', ' ', 'g') AS norm FROM organizations o
)
SELECT
    (SELECT count(*) FROM (SELECT owner_id FROM organizations WHERE status IN ('PENDING','ACTIVE','SUSPENDED') GROUP BY owner_id HAVING count(*) > 5) x) AS owners_over_max_owned,
    (SELECT COALESCE(max(c), 0) FROM (SELECT count(*) AS c FROM organizations WHERE status IN ('PENDING','ACTIVE','SUSPENDED') GROUP BY owner_id) x) AS max_owned_found,
    (SELECT count(*) FROM (SELECT owner_id FROM organizations WHERE status = 'PENDING' GROUP BY owner_id HAVING count(*) > 1) x) AS owners_with_many_pending,
    (SELECT count(*) FROM (SELECT norm FROM n WHERE status IN ('ACTIVE','SUSPENDED') GROUP BY norm HAVING count(*) > 1) x) AS name_conflicts_live,
    (SELECT count(*) FROM (SELECT norm FROM n GROUP BY norm HAVING count(*) > 1) x) AS name_groups_any_status,
    (SELECT count(*) FROM n WHERE norm = '') AS orgs_without_name,
    (SELECT count(*) FROM organizations o JOIN users u ON u.id = o.owner_id WHERE o.status = 'ACTIVE' AND NOT u.is_active) AS active_with_inactive_owner;
