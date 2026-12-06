# P2 PR A release runbook (members table, dual write)

What ships: V56 creates `organization_members` and copies `organizations.owner_id` into it as `OWNER`; new organizations (`POST /organizations`) and the dev seed write the OWNER row in the same transaction as the organization. **No read path changes**: every access check still uses `owner_id`, so behaviour for users is identical.

Release = merge this PR into `dev`, then `dev` into `main` (deploy on push to `main`, stop-then-start on Render Free). Start only after P1b is confirmed healthy on production. SQL files are in `backend/src/main/resources/db/runbooks/` (not Flyway migrations).

## 1. Before the deploy
1. Run `p2a-precheck.sql` on production (read only, one row): `flyway_version >= 55`, `owners_missing_user = 0`. Note `organizations` (the number of rows V56 will insert).
2. Take the dump (outside git, never commit `*.dump`):
   `PGHOST=<session-pooler-host> PGUSER=postgres.<project-ref> ./scripts/local/release-67-precheck-and-dump.sh 55 backend/uitmerch-before-release-p2a.dump`

## 2. Deploy
Merge to `main`; wait for CI and the deploy job. Flyway runs V56 at startup (a few milliseconds on this table size). Production logs Flyway from WARN only: use the queries below.

## 3. After the deploy (checklist)
- [ ] Run `p2a-postcheck.sql` (one row): `organizations_without_one_owner = 0`, `owner_member_differs_from_owner_id = 0`, `members_not_owner = 0`, and `members_total = organizations_total = organizations` from the pre-check (plus any organization created since).
- [ ] Create a test organization as an organizer (`POST /api/v1/organizations`), run the post-check again: `members_total` grew by exactly 1.
- [ ] Smoke test of the organizer area (orders list, merch list) for an existing owner: unchanged.
- [ ] No ERROR in the logs.

## 4. Rollback
- Redeploy the previous image (Render Manual Deploy of the commit before this release). The table stays, unused; the old image does not know it and keeps working on `owner_id`.
- **If organizations are created while the old image runs and this release is deployed again:** V56 does not run twice, so those organizations have no member row. Run `p2a-fix-missing-owners.sql` (idempotent), then `p2a-postcheck.sql` (must be all zero).
- Dropping the table is never needed for a rollback. Never roll back below P1a.

## 5. Notes
- `owner_id` and the OWNER member are written together and must stay equal until P5 (transfer-ownership). `OrganizationMembershipFeatureTest` checks the invariant; the P1b ban rule keeps using `owner_id` until P5 (decision of 2026-12-05).
- There is no way to create a MANAGER yet (invitations arrive in P5), so every row is an OWNER row.
- Test fixtures now create the OWNER row too (`BackendFeatureTest.ownedOrganization`); a fixture that saves an `Organization` directly must add the member or the invariant test fails.
