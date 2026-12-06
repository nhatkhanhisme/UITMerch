-- P2 pre-deploy checks. READ ONLY.
-- The name rule of P2 (unique among ACTIVE and SUSPENDED organizations) is checked with an SQL APPROXIMATION of the Java
-- NameNormalizer (NFC, lower case, Vietnamese letters without diacritics, "đ" -> "d", whitespace collapsed). The Java
-- code is the source of truth: a name this query does not flag can still collide in Java (rare, e.g. other scripts).

-- 1. Owners above the quota (5 organizations in PENDING/ACTIVE/SUSPENDED) and owners with more than one PENDING.
SELECT u.id, u.email,
       count(*) FILTER (WHERE o.status IN ('PENDING','ACTIVE','SUSPENDED')) AS owned_live,
       count(*) FILTER (WHERE o.status = 'PENDING') AS pending
FROM organizations o JOIN users u ON u.id = o.owner_id
GROUP BY u.id, u.email
HAVING count(*) FILTER (WHERE o.status IN ('PENDING','ACTIVE','SUSPENDED')) > 5 OR count(*) FILTER (WHERE o.status = 'PENDING') > 1
ORDER BY owned_live DESC, pending DESC;

-- 2. Same normalized name among ACTIVE/SUSPENDED organizations (V58 aborts on these: fix by hand first). Must return no rows.
WITH n AS (SELECT o.id, o.name, o.status, o.owner_id, regexp_replace(translate(lower(btrim(normalize(o.name, NFC))), 'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ', 'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd'), '[\s\u00a0]+', ' ', 'g') AS norm FROM organizations o)
SELECT norm, count(*) AS organizations, array_agg(id ORDER BY id) AS ids, array_agg(name ORDER BY id) AS names, array_agg(status::text ORDER BY id) AS statuses
FROM n WHERE status IN ('ACTIVE','SUSPENDED') GROUP BY norm HAVING count(*) > 1;

-- 3. Same normalized name in any status (informational: the later ones get a -2, -3 slug suffix).
WITH n AS (SELECT o.id, o.name, o.status, regexp_replace(translate(lower(btrim(normalize(o.name, NFC))), 'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ', 'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd'), '[\s\u00a0]+', ' ', 'g') AS norm FROM organizations o)
SELECT norm, count(*) AS organizations, array_agg(id ORDER BY id) AS ids, array_agg(status::text ORDER BY id) AS statuses
FROM n GROUP BY norm HAVING count(*) > 1;

-- 4. Owners that are deactivated while their organization is ACTIVE (they have no OWNER who can log in).
SELECT o.id, o.name, u.email FROM organizations o JOIN users u ON u.id = o.owner_id WHERE o.status = 'ACTIVE' AND NOT u.is_active;
