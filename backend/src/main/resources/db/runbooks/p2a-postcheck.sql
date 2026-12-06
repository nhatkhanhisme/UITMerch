-- P2 PR A post-deploy check. READ ONLY, one statement, one row. All three "must be 0" columns must be 0 and
-- members_total must equal the number of organizations (until P5 invitations exist every member is an OWNER).
--   organizations_without_one_owner     organizations that do not have exactly one OWNER member
--   owner_member_differs_from_owner_id  organizations whose OWNER member is not owner_id
--   members_not_owner                   MANAGER rows (none can exist before P5)
SELECT
    (SELECT count(*) FROM organizations o WHERE (SELECT count(*) FROM organization_members m WHERE m.org_id = o.id AND m.role = 'OWNER') <> 1) AS organizations_without_one_owner,
    (SELECT count(*) FROM organizations o WHERE NOT EXISTS (SELECT 1 FROM organization_members m WHERE m.org_id = o.id AND m.role = 'OWNER' AND m.user_id = o.owner_id)) AS owner_member_differs_from_owner_id,
    (SELECT count(*) FROM organization_members WHERE role <> 'OWNER') AS members_not_owner,
    (SELECT count(*) FROM organization_members) AS members_total,
    (SELECT count(*) FROM organizations) AS organizations_total;
