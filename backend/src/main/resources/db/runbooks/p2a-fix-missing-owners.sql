-- P2 PR A repair: give every organization without an OWNER member its owner_id as OWNER. Idempotent.
-- Needed only after a rollback to the previous image followed by new organizations being created, then a second deploy
-- (V56 does not run twice, so those organizations have no member row). Run it, then run p2a-postcheck.sql.
INSERT INTO organization_members (org_id, user_id, role, created_at)
SELECT o.id, o.owner_id, 'OWNER', COALESCE(o.created_at, now()) FROM organizations o
WHERE NOT EXISTS (SELECT 1 FROM organization_members m WHERE m.org_id = o.id AND m.role = 'OWNER')
ON CONFLICT (org_id, user_id) DO NOTHING;
