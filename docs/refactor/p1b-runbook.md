# P1b release runbook (organization state machine + V55)

Release = merge of the P1b PR into `dev`, then `dev` into `main` (deploy on push to `main`, stop-then-start on Render Free: a few minutes of downtime, so deploy in a quiet hour). Only start after P0 + P1a are confirmed healthy on production and the P1a frontend (labels for `REJECTED`/`SUSPENDED`/`ARCHIVED`) is live.

SQL files live in `backend/src/main/resources/db/runbooks/` (they are not Flyway migrations).

## 1. Before the deploy
1. Run `p1b-precheck-summary.sql` on production (one read-only SELECT, one row; the Supabase SQL editor shows only the last statement). Required: `latest_flyway_version >= 54` and `must_be_zero = 0`. Write down `v55_to_suspended`, `v55_to_rejected` and `status_overview`. For the per-organization list run `p1b-precheck.sql` (sections 2 to 5).
2. Look at 5a (INACTIVE organizations with open orders: they become `SUSPENDED` and keep handling them) and 5b (ACTIVE organizations whose owner is deactivated: they stay ACTIVE on purpose, V46 is not an admin action).
3. Take the database dump with the local script of release #67 (`scripts/local/`, outside git), expecting Flyway 54 and writing `backend/uitmerch-before-release-p1b.dump` (ignored by git, never commit `*.dump`):
   `PGHOST=<session-pooler-host> PGUSER=postgres.<project-ref> ./scripts/local/release-67-precheck-and-dump.sh 54 backend/uitmerch-before-release-p1b.dump`
   The script refuses to run if Flyway is not at 54 or the file already exists, and verifies the dump.
4. Confirm the P1a frontend is live (organization status labels).

## 2. Deploy
Merge to `main`; wait for CI and the deploy job. Flyway runs V55 on startup. Production logs Flyway only from WARN, so the `RAISE NOTICE` line of V55 is not visible on Render: use the read-only query in the checklist below.

## 3. After the deploy (checklist)
- [ ] `SELECT count(*) FROM organizations WHERE status = 'INACTIVE';` is `0`. If not, re-run the `UPDATE` of V55 (the migration file is idempotent; run its `DO` block as a script).
- [ ] Migrated counts equal the pre-check (`v55_to_suspended`, `v55_to_rejected`):
  `SELECT to_status, count(*) FROM organization_status_history WHERE source = 'MIGRATION' AND from_status = 'INACTIVE' GROUP BY to_status;`
- [ ] Every organization has exactly one MIGRATION row (must return 0 rows):
  `SELECT org_id FROM organization_status_history WHERE source = 'MIGRATION' AND from_status = 'INACTIVE' GROUP BY org_id HAVING count(*) > 1;`
- [ ] `SELECT status, count(*) FROM organizations GROUP BY 1;` matches the pre-check `status_overview` (INACTIVE rows moved, nothing else changed).
- [ ] `GET /api/v1/public/organizations` no longer lists suspended or rejected organizations; an ACTIVE one still appears. `GET /api/v1/public/merch/popular` is 200.
- [ ] As admin: approve a PENDING test organization, suspend it with a reason, reactivate it, then open `/status-history`: 3 rows, newest first.
- [ ] As admin: `POST .../suspend` without a body returns 400; `POST .../approve` on an ACTIVE organization returns 409.
- [ ] Old admin UI still works: `PATCH /admin/organizations/{id}/status` returns 200 with a `Deprecation: true` header for PENDING/SUSPENDED to ACTIVE and PENDING/ACTIVE to INACTIVE.
- [ ] Merch of a suspended organization stays `PUBLISHED` in the database and reappears after reactivation.

## 4. Rollback
- **Code only (bug):** redeploy the P1a commit on Render (Manual Deploy). P1a does not understand `REJECTED`/`SUSPENDED` rows created by V55 or by new actions as anything but "not ACTIVE", so nothing is shown publicly that should not be.
- **Put the data back too:** after the P1a deploy is up and before admins touch organizations, run `p1b-rollback-v55.sql`. It reverts only organizations whose latest history row is the V55 row and whose status still matches; it appends a `ROLLBACK_V55` history row. Organizations changed by an admin since the migration are left alone: restore the dump for those. Re-running the script is harmless.
- **Going forward again** after a rollback: deploying P1b runs V55 only if it has not run; if Flyway already recorded V55 as applied, run the `DO` block of `V55__migrate_inactive_organizations.sql` by hand to migrate the organizations the rollback turned back into `INACTIVE`.
- Never roll back below P1a (see `organizer-flow.md`).

## 5. Behaviour changes to tell the team
- Suspending an organization no longer archives its merch; the organization status alone hides it.
- Deactivating an owner suspends their ACTIVE organizations (history source `SYSTEM`, audit action `ORGANIZATION_SUSPENDED_OWNER_DEACTIVATED`). Reactivating the user does not reactivate them; an admin does it with `reactivate`.
- A wrong transition is a 409; a missing reason for reject/suspend/archive is a 400.
- ARCHIVED is terminal and needs: REJECTED, or SUSPENDED for at least `app.organization.archive-min-suspended-minutes` (default 10), and no order that is not completed or cancelled.
- Counter `uitmerch.deprecated.endpoint{endpoint="PATCH /admin/organizations/{id}/status"}` tells when the old endpoint can go (contract phase).
