# P2 PR C release runbook (names and slug: V57, V58, V59)

What ships:
- **V57** adds `organizations.slug` and `organizations.name_normalized` (nullable, indexed).
- **V58**, the first **Java** migration (`src/main/java/db/migration`), fills them with the application's own `NameNormalizer` and `SlugGenerator`. It **aborts the application start** when two ACTIVE or SUSPENDED organizations have the same normalized name (it prints the list).
- **V59** makes both columns NOT NULL, adds the unique indexes `uq_organizations_slug` (any status) and `uq_organizations_name_normalized_live` (ACTIVE and SUSPENDED only), and a safety trigger so an older image can still create organizations after a rollback.
- Rules in the application: creating, resubmitting or renaming an organization to the name of an ACTIVE or SUSPENDED one is a 409; approving a PENDING organization whose name was taken meanwhile is a 409; PENDING, REJECTED and ARCHIVED organizations do not hold a name. The slug is stored only (no URL uses it yet); equal slugs get `-2`, `-3`.
- `scripts/FlywayMaintenance.java` and `flyway-maintenance.sh` now read migrations from the classpath (compiled classes), otherwise `validate` cannot resolve V58.

**This is the one P2 release that can stop the application from starting** (V58 abort). Follow the steps in order. Rollback target: **`7bdb3a0`** (B1 to B3 release, live now).

SQL files are in `backend/src/main/resources/db/runbooks/`.

## 1. Immediately before the release (REQUIRED)
1. **Run `p2-precheck-summary.sql` again on production, right before merging** (the first run is from 2026-12-06; names change). **`name_conflicts_live` must be 0.** If it is not, STOP: run `p2-precheck.sql` section 2, rename the newer organization of each group by hand (keep the older one; decision of 2026-12-05), run the summary again. Do not merge while it is not 0.
2. `name_groups_any_status`: informational. Each extra organization with the same name gets a numbered slug (`-2`, `-3`), which is fine.
3. Take the dump (outside git, never commit `*.dump`; Flyway must be at 56):
   `PGHOST=<session-pooler-host> PGUSER=postgres.<project-ref> ./scripts/local/release-67-precheck-and-dump.sh 56 backend/uitmerch-before-release-p2c.dump`
4. Release in a quiet hour: stop-then-start, and a failed V58 keeps the new instance from starting while the old one is already stopped.

## 2. Deploy
Merge to `main`; wait for CI and the deploy job. Flyway runs V57, V58, V59 at startup (milliseconds on 38 organizations). If the deploy does not become healthy, read the Render log: a V58 abort says `V58 aborted: ACTIVE or SUSPENDED organizations share a normalized name` followed by the ids and names. Fix the names (section 1) and redeploy; nothing was changed (V58 runs in one transaction and the schema stays at V57).

## 3. After the deploy (checklist)
- [ ] `p2c-postcheck.sql` (one row): `flyway_version = 59`, `missing_slug_or_name = 0`, `duplicate_slugs = 0`, `live_name_conflicts = 0`, `organizations_total` equals the pre-check count (plus anything created since). `numbered_slugs = 0` if the pre-check showed no shared names.
- [ ] `p2a-postcheck.sql` still all zero.
- [ ] As an organizer: create a test organization; it appears in `/organizations/mine`; after approving it, creating another one with the same name in other case or without diacritics answers 409 (clean the test data afterwards).
- [ ] As admin: approve a PENDING test organization; no 5xx. Rename an organization to the name of another ACTIVE one: 409.
- [ ] Public API 200, no ERROR in the logs.

## 4. Rollback
- **Redeploy `7bdb3a0`** (Render Manual Deploy). The older image does not know the two columns; V59's trigger fills them when it inserts an organization, so creating organizations keeps working, and its renames keep `name_normalized` in step. It does not enforce the unique name rule (it can create a PENDING duplicate; approving that one hits the unique index and answers 500 in that image).
- The new columns, indexes and trigger stay in the schema; nothing needs to be dropped.
- **Going forward again** after a rollback needs no repair: V57 to V59 are already applied. If organizations were renamed while the older image ran, the trigger kept their `name_normalized` (SQL approximation of the Java rule, the same for Vietnamese letters).
- Never roll back below P1a.

## 5. Notes for later phases
- `NameNormalizer` is the single definition of "same name". Changing it needs a NEW migration that backfills `name_normalized` again (V58 must not be edited).
- The SQL in `p2-precheck*.sql` and in V59's trigger is an approximation for Vietnamese names (checked against the Java class by `RunbookSqlFeatureTest`); Java decides.
- Deferred from the original P2 plan, not in this PR: the admin `nameConflict` flag in the organization list, and the optional `slug` parameter of `approve`.
