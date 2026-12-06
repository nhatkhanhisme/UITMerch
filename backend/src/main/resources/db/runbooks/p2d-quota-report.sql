-- P2 PR D quota report. READ ONLY. One row per user who owns 5 or more organizations in PENDING/ACTIVE/SUSPENDED,
-- or 2 or more PENDING ones, or submitted 5 or more times in the last 24 hours. Empty result = nobody is at a limit.
-- Existing organizations are never changed by the quota; these users only cannot submit one more until they are under it.
--   live_owned     OWNER organizations in PENDING, ACTIVE or SUSPENDED (limit 5)
--   pending_owned  OWNER organizations in PENDING (limit 1)
--   submissions_24h  times the user put an organization into PENDING (create or resubmit) in the last 24 hours (limit 5)
SELECT u.id AS user_id,
       count(*) FILTER (WHERE o.status IN ('PENDING', 'ACTIVE', 'SUSPENDED')) AS live_owned,
       count(*) FILTER (WHERE o.status = 'PENDING') AS pending_owned,
       (SELECT count(*) FROM organization_status_history h
         WHERE h.actor_id = u.id AND h.to_status = 'PENDING' AND h.created_at >= now() - interval '24 hours') AS submissions_24h
FROM users u
JOIN organization_members m ON m.user_id = u.id AND m.role = 'OWNER'
JOIN organizations o ON o.id = m.org_id
GROUP BY u.id
HAVING count(*) FILTER (WHERE o.status IN ('PENDING', 'ACTIVE', 'SUSPENDED')) >= 5
    OR count(*) FILTER (WHERE o.status = 'PENDING') >= 2
    OR (SELECT count(*) FROM organization_status_history h
         WHERE h.actor_id = u.id AND h.to_status = 'PENDING' AND h.created_at >= now() - interval '24 hours') >= 5
ORDER BY live_owned DESC, u.id;
