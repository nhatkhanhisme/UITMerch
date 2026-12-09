# Trạng thái refactor organizer flow

Cập nhật lần cuối: 2026-12-07. Kế hoạch đầy đủ: [`organizer-flow.md`](organizer-flow.md). Đọc cả hai file này trước khi làm việc trên refactor.

## Status as of 2026-12-04
Written in English because it is repository content (see `CLAUDE.md`); the older sections below stay in Vietnamese.

**Production**
- The Redis cache hotfix (#71) is live on Render (deploy 2026-12-04T01:45Z) and Vercel. Public endpoints answer 200 and the cache is hit. Details: `docs/postmortems/2026-12-03-redis.md`.

**Merged**
- #71 into `main` (hotfix); #74 (CI checks on `dev`) and #70 (`.gitignore`) into `dev`.
- #75 (merge of `main` into `dev`, merge commit), #69 (this file moved under `docs/refactor`) and #73 (English-only rule for GitHub content) into `dev`.

**Still open**
- #76: default `REDIS_CONNECT_TIMEOUT` raised to 2 s and the postmortem corrected with the confirmed production facts.
- This documentation PR: the plan note from `af20e25` (`organizer-flow.md`, `users-by-id` stays in a local Caffeine cache) and this status update.
- #67: release of P0 + P1a from `dev` to `main`. Do it after the PRs above are merged: update the branch, rerun CI, then follow the runbook in the PR description.
- #63: the "Risks & rollback" section is being written by the maintainer.
- Flaky test `ProfileStartupIntegrationTest` (HikariPool-N housekeeper; the application context may not close fully): to be investigated in a separate PR.
- Closed without merging: #72, its content reached `dev` through #75.

## P1b: LIVE on production (2026-12-05)
- #81 (P1b) and #80 (hotfix sync) reached `main` through release PR #82 (merge commit `a647219`). Render live at 2026-12-05T14:49Z, Vercel READY.
- Post-deploy checks by the maintainer: V55 success; 0 organizations in `INACTIVE`; 0 `MIGRATION` history rows (matches the pre-check: nothing to migrate); status ACTIVE 37 / PENDING 1; no ERROR in the logs.
- Rollback target stays `55c2ecc` (the version before P1b, with hotfix #79); never below P1a. Runbook: `p1b-runbook.md`.
- What shipped: state machine in the domain, admin action endpoints + `status-history`, owner `resubmit`, deprecated `PATCH /status` adapter, no more cascade archive of merch, banning an owner suspends their ACTIVE organizations, V55 (no-op on production data), `deleteMerch` evicts `popular-merch`.

**Decisions taken by the agent**
- Any PATCH pair outside the four old ones (including targets `REJECTED`/`SUSPENDED`/`ARCHIVED`/`PENDING`) is a 409 (the P1a 400 for new values ended with P1a).
- `approve` only from PENDING and `reactivate` only from SUSPENDED (both end in ACTIVE; the table alone would let each start from the other's status).
- Reasons on reject/suspend/archive are trimmed; Vietnamese default reasons for the adapter and for the owner-ban suspension (names the owner's full name, falling back to email).
- Owner-ban history row: source `SYSTEM`, actor = the admin who deactivated.
- Test fixtures set organization status by SQL (`BackendFeatureTest.withStatus`) because they need states the machine forbids.
- ARCHIVED guard failures are 409 (business rule), not 400.
- Owner edits stay allowed for every status except ARCHIVED (INACTIVE included, until V55 runs).

**Still open from P1b**
- The admin frontend still uses the deprecated PATCH (works through the adapter); no UI yet for reasons or `status-history`.
- `UITMerch-ops-hardening` worktree is kept: PR #63 is still open.

## Backlog (operations)
- Every start logs a few `Unable to connect to Redis` WARN lines in the first 1 to 2 seconds. They are cache misses, not failures. Consider making the app wait for Redis before serving (readiness) so the first requests do not run uncached.

## P2 preparation (no code, no code branch yet)
Written 2026-12-05 from `dev` at `a268cc0`, reading the P2 section of `organizer-flow.md` against the real code.

### 1. The plan checked against the code
**Call sites of `getOwnOrganizationEntity` (what moves to `OrgAccess`): 30**, plus 4 places that load an organization by owner directly.

| Module | Sites | Notes |
|---|---|---|
| order (`OrderService`) | 9 | `getOrgOrders`, `getOrgOrder`, `updateOrderStatus`, `completePickup`, `createPickupSchedule`, `getPickupSchedules`, `getPickupScheduleOrders`, `getPickupScheduleOrderPage`, `cancelOrgOrder` |
| event | 7 | create, list, get, update, delete, attach, detach |
| merch | 5 | create, list, get, update, delete |
| campaign | 5 | `CampaignService` 3, `CampaignReadService` 2 |
| pickup | 2 | `verify`, `checkIn` (both then call `OrderService`, so the gate runs twice) |
| analytics | 1 | |
| order history | 1 | `OrderHistoryService.forOrganization` |
| direct by owner (not via the helper) | 4 | `OrganizationService.updateOrganization`, `OrganizationService.resubmit` (row lock, P1b), `ImageUploadController:33`, `getOwnOrganizations` (`findByOwnerId`) |

Other readers of `owner_id`: `OrderService` 763, 771, 786 (`notifyOrganizer`: in-app and SSE to the owner) and 866 (cancel email); `AdminOrgService.suspendOrganizationsOfDeactivatedOwner` (P1b ban rule, `findIdsByOwnerIdAndStatus`). Controllers with `hasRole('ORGANIZER')`: 11 files (analytics, campaign x2, upload, event, merch, organizer notifications, order, order history, organization, pickup); they stay until P3. 8 test fixtures build `Organization` directly and need the `createOwnedOrg` helper.

**Migrations V56 to V59 and the first Java migration (V58)**
- `application.yaml` has `flyway.locations: classpath:db/migration`. A class `db.migration.V58__...` under `src/main/java/db/migration/` is found by that location; no config change for the application, `test-postgres.sh`, CI (`maven.yml` runs the Maven tests) or the Docker image. Spring Boot's fat jar scanning supports it.
- It must NOT use Spring beans (Flyway runs before the context): use `Context.getConnection()` and plain JDBC only. It runs in a transaction like a SQL migration, so a conflict (duplicate name among ACTIVE/SUSPENDED) rolls it back and the application does not start. Implement `getChecksum()` (a constant) so it is validated like a SQL file.
- **`backend/scripts/FlywayMaintenance.java` and `flyway-maintenance.sh` must change in the same PR**: they use `locations("filesystem:src/main/resources/db/migration")` and a dependency-only classpath, so after V58 is applied `validate` would report an applied migration that is not resolved locally. They need `classpath:db/migration` plus `target/classes` (compile first).
- `MigrationUpgradeFeatureTest` and `InactiveOrganizationMigrationFeatureTest` use the default classpath location, so they pick up V58. Both need `setTransactionalLock(false)` (V44 builds indexes concurrently); the new tests for V58 must do the same.
- Local H2 runs without Flyway: `nameNormalized` and `slug` must also be set in Java (`@PrePersist`), as the plan says.
- Production: V58 runs at startup like every migration. Its risk is the abort on a name conflict, which is why the pre-check SQL below must be clean first.

**Quota (`max-owned` 5, one PENDING per user) and name conflicts: read-only SQL for production**, tested on PostgreSQL (`RunbookSqlFeatureTest`):
- `backend/src/main/resources/db/runbooks/p2-precheck-summary.sql`: one SELECT, one row (`owners_over_max_owned`, `max_owned_found`, `owners_with_many_pending`, `name_conflicts_live`, `name_groups_any_status`, `orgs_without_name`, `active_with_inactive_owner`).
- `p2-precheck.sql`: the per-user and per-name detail. Expected: `name_conflicts_live = 0`. Over-quota users and users with several PENDING are grandfathered, never blocked. The name normalization in SQL is an approximation of the Java `NameNormalizer` (Vietnamese diacritics and `đ`); Java stays the source of truth.

**Parts of the plan that are out of date after P1b and hotfix #79**
1. `CheckoutSecurityService:86` (join `users owner` to `EXISTS` OWNER member) no longer exists: #79 removed the owner check; selling is decided by `organizations.status` only. Drop that item and the test "checkout when the owner is inactive through membership". Replace by a test that membership changes never affect checkout.
2. The P1b ban rule finds organizations by `owner_id`. Once P5 transfer-ownership exists, `owner_id` (= created_by) is no longer the OWNER. Decide in P2 or at the latest in P5: change `findIdsByOwnerIdAndStatus` to "organizations where the user is an OWNER member". Until a transfer exists both are the same set.
3. P1b added `resubmit` with a row lock and the history rows. The gate for resubmit needs a locking variant of `OrgAccess` (`ORG_SETTINGS`), not only `require(...)`.
4. P1b added `approve` and `reactivate`. The partial unique index on `name_normalized` (ACTIVE/SUSPENDED) can now fire in both: `AdminOrgService.apply` must map `DataIntegrityViolationException` to 409, and the reactivate path needs a test too (the plan only names approve).
5. ARCHIVED and REJECTED organizations are outside the unique index and outside the quota by design; confirm that the quota query uses `PENDING|ACTIVE|SUSPENDED` exactly as the plan says (an ARCHIVED shop frees its name and its slot).
6. Quota applies to `resubmit` too (REJECTED to PENDING takes the one PENDING slot).
7. Until P5 there is no way to create a MANAGER (no invitations). P2 membership is OWNER-only in production; the MANAGER rows of the permission matrix are exercised by fixtures only.
8. The plan says `MigrationUpgradeFeatureTest` hard-coded a migration count; P0 already fixed that.

### 2. Proposed split into small PRs (each deployable and rollbackable alone)
All are additive until the last step of each; the rollback of every PR is "redeploy the previous image" (state which image in each runbook). Suggested order A, B1, B2, B3, C, D.

| PR | Content | Migration | Risk / rollback |
|---|---|---|---|
| **A. Members table** | V56 enum + `organization_members` + OWNER backfill from `owner_id`; entity/repo; `POST /organizations` and `DevDataInitializer` write the OWNER row in the same transaction; fixture helper `createOwnedOrg`. No read path changes. | V56 | Pure additive. Rollback: previous image; the table stays unused. Post-check: organizations without an OWNER member = 0 (an org created by the old image after V56 would have none: stop-then-start prevents it, the SQL catches it). |
| **B1. `OrgAccess` + read-mostly modules** | `OrgAccess` (404 non-member, 403 missing permission, per-request cache), permission enums; switch analytics, campaign, pickup, order history. One commit per module. | none | OWNER-only behaviour identical. Rollback: previous image. |
| **B2. Catalog modules** | merch (5), event (7); `CATALOG_WRITE`. | none | Same. |
| **B3. Orders + the rest** | order (9), `OrganizationService.update/resubmit`, `ImageUploadController`, `GET /mine` by membership with `myRole`; `notifyOrganizer` to members with `ORDER_MANAGE`; cancel email to OWNER only; unify the 404 for an order of another organization (today 400, leaks existence); remove `getOwnOrganizationEntity`. | none | Medium (order flow). Rollback: previous image. |
| **C. Names, slug** | V57 columns, `NameNormalizer`, `SlugGenerator`, V58 Java backfill, V59 unique indexes, 409 on duplicates, `nameConflict` flag for admins, `approve` takes a `slug`; update `FlywayMaintenance`. | V57, V58, V59 | The only PR that can stop the application from starting (V58 aborts on a live-name conflict). Needs `p2-precheck-summary.sql` clean right before the deploy and the dump. Rollback: previous image works (columns nullable until P3); indexes stay. |
| **D. Quota** | `app.organization.max-owned`, one PENDING per user, user-row lock, `org-create:user` rate limit 5/day, grandfathering. | none | Behaviour change for users near the limit; config flag lets support raise it without a deploy. Rollback: previous image. |

Why this order: A first (everything else reads it); B1 to B3 shrink the change per deploy and give the order flow its own release; C is independent of B and could move earlier if you want conflicts surfaced sooner (the pre-check already shows them); D last because it is the only user-visible limit.

### 3. Product decisions needed before code (please answer)
1. **MANAGER before P5.** Ship P2 (members, permissions) while no invitation exists, so production only has OWNER rows until P5? Or hold B3 until P5 is ready? Recommended: ship, it is invisible to users.
2. **Duplicate names today.** If the pre-check shows two ACTIVE/SUSPENDED organizations with the same normalized name, who renames which one before C? (V58 refuses to start otherwise.) Rule proposed: keep the older, rename the newer by hand.
3. **Name equality.** Are "CLB Đồ Họa", "clb do hoa" and "CLB  Đồ  Họa" the same name? Plan says yes (diacritics, case, whitespace ignored). Confirm.
4. **Slug.** Auto-generated from the name, stored only, not used in public URLs yet; admin can choose it at approve (`^[a-z0-9]+(-[a-z0-9]+)*$`, 60 chars). Confirm "stored only for now".
5. **Quota numbers.** 5 owned organizations (PENDING|ACTIVE|SUSPENDED) and 1 PENDING per user, 5 creations per day per user; users already above are grandfathered (kept, cannot create more). Confirm the numbers.
6. **Order notifications.** Members with `ORDER_MANAGE` get the in-app/SSE notification, only the OWNER gets the cancel email. Confirm.
7. **404 instead of 400** when an order id belongs to another organization (information leak fix). It changes an existing assertion in `OrganizationIsolationFeatureTest`. Confirm.
8. **Ban rule by OWNER membership** (point 2 above): in P2, or in P5 with transfer-ownership?
9. **ADMIN on org-scoped endpoints.** After B1 to B3 an admin who is not a member gets 404 on organizer endpoints (today 403 by role). Confirm that admins keep using the `/admin` endpoints only.

### 4. Maintainer answers (2026-12-05) and pre-check result
Production `p2-precheck-summary.sql`: `owners_over_max_owned = 0`, `max_owned_found = 4`, `owners_with_many_pending = 0`, `name_conflicts_live = 0`, `name_groups_any_status = 0`, `orgs_without_name = 0`, `active_with_inactive_owner = 35`.

All 9 decisions are recorded in `organizer-flow.md` (block at the start of the P2 section). In short: ship P2 before invitations; keep the older name, 409 on a unique-name hit; names compare without diacritics, case and extra spaces; slug stored only; quota 5 / 1 PENDING / 5 per day with grandfathering, also on `resubmit`; notify by `ORDER_MANAGE`, cancel email to OWNER only; another organization's order is a 404; the ban rule stays on `owner_id` until P5 (P2 adds an invariant test `owner_id` = OWNER member); admin without membership gets 404.

**Rule for PR C:** its runbook must require running `p2-precheck-summary.sql` again right before the release (`name_conflicts_live` must be 0).

### 5. Progress
- PR A (`feature/organization-p2a-members`): live on production (see "P2 PR A: LIVE"). Next PRs (B1 and later) start only after the maintainer confirms A is on production.

## P2 PR A: LIVE on production (2026-12-06)
- #84 reached `main` through release PR #85 (merge commit `a12a4e2`); Render live at 2026-12-06T05:55Z.
- Post-deploy checks by the maintainer: Flyway 56; `organizations_without_one_owner = 0`; `owner_member_differs_from_owner_id = 0`; `members_not_owner = 0`; `members_total = organizations_total = 38`.
- Rollback target: `a647219` (the P1b release). Runbook: `p2a-runbook.md`.
- B1 to B3 were released together (#91, see "P2 B1 to B3: LIVE"; no migration). Rollback target for that release: `a12a4e2` (the P2 PR A release, live now). B2 (merch, event) and B3 (order, `ImageUploadController`, `/mine`, `OrganizationService.update/resubmit`, 404 unification, notifications) are separate PRs into `dev`; the combined runbook is `p2b-runbook.md` (in the B3 PR, with the list of the places that still use `owner_id`). C (V57 to V59) and D follow after that release.

## Backlog (CI)
- The first CI run on `main` after #85 failed with "Maven dependency resolution failed" (temporary network error) and passed on re-run. The dependency and secret scan job should retry the Maven resolve once or twice before failing, because a transient error blocks the deploy.

## P2 B1 to B3: LIVE on production (2026-12-06)
- #87 to #90 reached `main` through release PR #91 (merge commit `7bdb3a0`); Render live at 2026-12-06T07:54Z, CI green on the first run.
- Post-deploy: no ERROR in the logs, no 4xx/5xx request after the deploy, public API answers 200. Pre-check before the release: `p2a-postcheck.sql` clean (38 organizations, 38 OWNER rows). The organizer smoke test is done by the maintainer.
- Rollback target: `a12a4e2` (P2 PR A). Runbook: `p2b-runbook.md`. No migration.
- PR C (names and slug, V57 to V59) is in review on branch `feature/organization-p2c-names-slug`, runbook `p2c-runbook.md` (the pre-check `p2-precheck-summary.sql` must be re-run right before its release; `name_conflicts_live` must be 0). D (quota) after C.

## P2 C: LIVE on production (2026-12-06)
- #92 reached `main` through release PR #93 (merge commit `7954a9a`); Render live at 2026-12-06T09:07Z, CI green.
- Post-deploy: Flyway 59 (V57, V58, V59 success); `missing_slug_or_name = 0`; `duplicate_slugs = 0`; `live_name_conflicts = 0`; `p2a-postcheck.sql` clean; 38 organizations; example slug of the Khoa KHMT organization: `khoa-khoa-hoc-may-tinh`.
- Rollback target: `7bdb3a0` (B1 to B3). Runbook: `p2c-runbook.md`.

## P2 D (quota): LIVE on production (2026-12-07)
- #95 reached `main` through release PR #96 (merge commit `33d6b52`); Render live at 2026-12-07T03:50Z, logs clean. No migration. Rollback target: `7954a9a` (P2 C). Runbook: `p2d-runbook.md`.
- Quota: 5 owned (PENDING/ACTIVE/SUSPENDED), 1 PENDING, 5 submissions per rolling 24 h, on create and resubmit; refusals are 409; grandfathered.
- P0 to P2 are all live.

## P3 group 1: LIVE on production (2026-12-07)
- #97, #98 and #99 reached `main` through release PR #100 (merge commit `8cfbc81`); Render live at 2026-12-07T08:23Z, CI green, no ERROR, 4xx or 5xx in the logs. No migration. Rollback target: `33d6b52`. Runbooks: `p3a-runbook.md`, `p3d-runbook.md`.
- Production has 2 active ADMIN accounts. The second one was promoted by SQL on 2026-12-07, so `admin_audit_log` has no row for it; the maintainer decides whether to add one by hand (the log has no update or delete path, an insert is the only way).

## P3 group 2: LIVE on production (2026-12-07)
- #101 reached `main` through release PR #102 (merge commit `ff53d10`); Render live at 2026-12-07T16:19Z, CI green, logs clean. Rollback target: `8cfbc81`. Runbook: `p3b-runbook.md`.
- Post-check: Flyway 60 (V60 success), `users.registration_id uuid NULL`, 44 users, 4 unverified, 2 active ADMIN. Metrics `legacy_verify` and `legacy_resend` start counting now; the flag `app.auth.accept-legacy-verify` goes off in P6 after 7 days at 0.

## P3 group 3: LIVE on production (2026-12-08)
- #103 and #104 reached `main` through release PR #105 (merge commit `90ba60d`); Render live at 2026-12-08T10:03Z, CI green, logs clean. Rollback target: `ff53d10`. Runbooks: `p3c-runbook.md`, `p3e-runbook.md`.
- Post-check: Flyway 62 (V61, V62 success); 38 organizations all type `OTHER`, 0 `OFFICIAL_STORE`, 0 evidence rule violations; `organization_uploads` exists, 0 stale reservations, 0 organizations that are not ACTIVE over the limit.

## P3: decisions and progress (started 2026-12-07)
Pre-check on production (2026-12-07): Flyway 59; users CUSTOMER 12 / ORGANIZER 30 / ADMIN 2; inactive 35 (V46 seed); unverified 4 (all older than 30 days); `organizers_without_org` 1; `owners_not_organizer_role` 0; organizations 38 (PENDING 1, REJECTED 0); `merch_drafts_in_pending_orgs` 0; logos 37, covers 2; notifications 34 (admins 0); `jobs_pending` 0; `jobs_dead` 104 (102 EMBEDDING from 03 to 05/10, 2 EMAIL from 19/10, all old); email per day max 2. `background_jobs` has no error column (F1 adds `last_error`).

The 11 decisions are recorded in `organizer-flow.md` (block before the P3 text). They answer every question in "3. Product decisions needed before code" below. Release groups: (1) A + D, (2) B, (3) C + E, (4) F1 + F2. A release PR `dev` to `main` is opened per group and the next group starts only after the maintainer confirms the previous one is live.

| PR | State |
|---|---|
| A: remove `hasRole('ORGANIZER')` | LIVE (#98, release #100). `POST /organizations` keeps the role until C; `OrganizerNotificationController` is left to F2 |
| D: draft merch while PENDING | LIVE (#99, release #100). Embeddings: PENDING drafts are not embedded; publishing (ACTIVE only) embeds |
| B: unified registration + `registrationId` (V60) | LIVE (#101, release #102) |
| C: full `POST /organizations` (V61), CUSTOMER may create | LIVE (#103, release #105) |
| E: upload limits for organizations that are not ACTIVE (V62) | LIVE (#104, release #105) |
| F1: `ORG_NOTICE` outbox, `dedupe_key`, `last_error`, DEAD cleanup (V63 to V65) | in review, branch `feature/notification-p3f1-org-notice-outbox`, runbook `p3f1-runbook.md` |
| F2: unified `/api/v1/notifications`, bell by `/organizations/mine` | not started (release group 4 with F1) |

Backlog added for P3: retry the Maven resolve once or twice in the security scan job (it failed transiently twice); update the Email section of `backend/CLAUDE.md` for the outbox (in F1); clean up stale unverified accounts (decision 3).

PR F2 (unified notifications, no migration): in review on branch `feature/notification-p3f2-unified-api`, runbook `p3f2-runbook.md`; release group 4 with PR F1. `/api/v1/notifications` for every signed-in user, the bell follows it (not the role), the old customer and organizer routes are deprecated aliases (removed in P6 when `uitmerch.deprecated.endpoint` is 0). After F2 no `hasRole('ORGANIZER')` is left in the code, which was the entry condition of P4.

Backlog from PR E (not scheduled):
- Deleting an image does not give quota back: there is no delete route, so a PENDING organization that wants to replace a file still spends a slot. Add a delete route that removes the storage object and the `organization_uploads` row together.
- An organization that was ACTIVE and is later SUSPENDED is counted only from the uploads recorded since release group 3 (older files are not in `organization_uploads`). Backfill from storage listing if that ever matters.

## P3 preparation (no code)
Written 2026-12-07 from `dev` at `2dda9cf` (P2 D merged, release PR #96 open), reading the P3 block of `organizer-flow.md` against the real code. Nothing below is implemented.

### 1. The plan checked against the code
| Plan says | Code today | Consequence |
|---|---|---|
| V60 to V65 | Latest is V59. V59 already made `slug` and `name_normalized` NOT NULL | **Drop V65.** P3 needs V60 to V64 at most; numbers are assigned in PR order |
| Rate limit `org-create:user` | P2 D quota (5 owned, 1 PENDING, 5 per day) covers it | **Drop**; no extra limiter |
| "one transaction: lock user, quota, name, slug, ..." for `POST /organizations` | Already done in P2 C and D (`OrganizationService.createOrganization`, `OrganizationQuota`), plus OWNER member and history row | P3 adds only `type`, `contactEmail`, `evidenceUrls` and the notice job |
| `approve` takes `slug` and `type` | `approve` takes neither; the `slug` parameter was deferred in P2 C | P3 adds `type` only; `slug` stays in the P2 C backlog |
| `POST /organizations` is `hasAnyRole('CUSTOMER','ORGANIZER')` (item 2) and `isAuthenticated()` (decision 5) | It is `hasRole('ORGANIZER')` today (`OrganizationController:41`); a CUSTOMER cannot create an organization | P3 uses `isAuthenticated()` plus an explicit ADMIN refusal (403), as decision 5 says |
| Remove `hasRole('ORGANIZER')` from 11 controllers | 52 annotations in: Merch, Event, OrganizerOrder, OrderHistory, Campaign, CampaignContext, Pickup, Analytics, ImageUpload, Organization (4 routes), **OrganizerNotification** | Every one except `OrganizerNotificationController` is reached through `OrgAccess` (P2 B). The notification controller is **user-scoped, not org-scoped**: no gate protects it, so it is removed from the list and handled by the unified API (PR F2) |
| Draft merch check at `MerchService:63-65`, publish at `:125` | Now `MerchService:66` (create) and `:128` (publish, in `updateMerch`) | Same change, new lines |
| Notifications: new `OutboxEmailService`, `BackgroundJobService`, "like V38" | The outbox exists (`background/`): jobs `EMAIL`, `EMBEDDING`, `ANNOUNCEMENT`; `enqueueEmail(template, recipient, args...)` has **no `dedupeKey`**; templates in `BackgroundJobDispatcher.sendMail` | As planned: add `ORG_NOTICE` kind, a `dedupe_key` column and the two templates. The kind CHECK was last rewritten in V38 |
| `Notification` gets `status_history_id` | `Notification` has `relatedOrderId` and (V38) `related_org_id`, `delivery_event_id`; no history link | V63 as planned; `related_org_id` already exists and is what P5 filters on |
| Customer bell `/customer/notifications` | `hasRole('CUSTOMER')` on all five routes; an ADMIN cannot read any notification | The unified API must accept every authenticated role (admins need `ORG_SUBMITTED`) |
| Register returns 201 and 409 for a taken email | Confirmed (`AuthController.register`, `AuthService.registerWithRole`: `UserAlreadyExistsException` 409) | Changing to 202 and a generic answer is a visible contract change, see decision 2 |
| Login of an unverified user: 403 without data | `UnverifiedEmailException` carries only a message; `handleAppException` returns `BaseResponse.error(message)` | A dedicated handler with `data.registrationId` is needed, as planned |
| `RegisterOrganizerRequest` identical to `RegisterRequest` | Same six fields and validations | Delete it, as planned |
| `backend/CLAUDE.md` "Email" section | Still describes `JavaMailEmailService` with `@Async` and six methods; the outbox (`OutboxEmailService`) is not mentioned | Fix the section in the notification PR |
| Frontend | `user.role === "ORGANIZER"` gates the whole organizer UI in 8 places (`TopNavBar`, `ProfilePage`, `AuthPage`, `NotificationBell`, `OrganizerDashboardPage`, `OrganizerProfilePage`, `CustomerProfilePage`); the bell picks `/organizer/notifications` by role; register errors are shown as text (409 today) | A CUSTOMER who creates an organization in P3 has **no organizer UI** until P4 (effective role) unless the FE gates on `/organizations/mine` instead, see decision 1 |

### 2. Proposed PRs (each deployable and rollbackable alone)
Order matters: A and D are small and need no migration; F1 comes after C so it can wire every transition including creation.

| PR | Content | Migration | Release / rollback notes |
|---|---|---|---|
| **P3-A** | Remove `hasRole('ORGANIZER')` from the 10 org-scoped controllers (`isAuthenticated()`); one commit per controller; matrix test "ADMIN and a CUSTOMER non-member get 404, a CUSTOMER MANAGER/OWNER works" (fixtures can already give a CUSTOMER a membership) | none | Pure relaxation guarded by `OrgAccess`. Rollback = redeploy the previous image, no data change. Nothing changes for users yet, because every organizer in production still has the ORGANIZER role |
| **P3-D** | Draft merch while PENDING: `OrganizationStatus.allowsDraftCatalog()` (PENDING, ACTIVE); publish still needs ACTIVE; REJECTED/SUSPENDED/ARCHIVED cannot create or edit drafts; public queries already require ACTIVE | none | Ends the "has merch means was ACTIVE" signal (V55 is long applied, so nothing depends on it) |
| **P3-B** | Unified registration: one `AuthService.register(request, role)`, 202 + generic answer, three branches (new / overwrite unverified / already verified), `users.registration_id`, `registrationId` on verify and resend, login 403 with `data.registrationId`, `sendRegistrationAttemptNotice`, `legacy_verify`/`legacy_resend` metrics, flag `app.auth.accept-legacy-verify`, `/register/organizer` deprecated alias | V60 (`users.registration_id`) | **Frontend must send `registrationId` right after this release** (the old client keeps working but stays exposed to the overwrite attack). Rollback: column ignored by the old code |
| **P3-C** | `POST /organizations` full body (`type`, `contactEmail`, `evidenceUrls`, old body still works with defaults + `Deprecation` header + counter), `OrganizationType` (varchar), `OFFICIAL_STORE` admin only (`approve` parameter and `PATCH /admin/organizations/{id}/type` with audit), CUSTOMER allowed, ADMIN refused, `contact_email`/`evidence_urls` only in the manage response | V61 (`type`, `contact_email`, `evidence_urls jsonb`) | Additive columns; the old image ignores them |
| **P3-E** | Upload limits for non-ACTIVE organizations: `organization_uploads`, reserve then confirm under the organization row lock, `app.storage.pending-org.*`, ARCHIVED refused | V62 (`organization_uploads`) | Rollback leaves the table unused |
| **P3-F1** | Notice outbox: `ORG_NOTICE` job kind, `background_jobs.dedupe_key`, `enqueueEmail` variant with `dedupeKey`, `OrganizationNoticeService.deliver(historyId)` (fan-out to in-app rows + one EMAIL job per recipient), new notification types, `notifications.status_history_id` + unique, `sendOrganizationStatusUpdate`; enqueue in the same transaction at every transition | V63 (types), V64 (jobs), V65 (notifications link) | Enqueue points: `createOrganization`, `resubmit`, the five admin actions, the deprecated PATCH adapter (it calls the actions), owner-ban suspension (`SYSTEM`). Not V55 |
| **P3-F2** | Unified `/api/v1/notifications` (list, unread-count, stream, read, read-all) for every authenticated role; old customer and organizer routes kept `@Deprecated`; admins can read | none | FE bell switches after this release |

Numbers V60 to V65 are indicative (file names are fixed when each PR is written). Suggested release grouping: A+D together; B alone (FE follows at once); C+E together; F1+F2 together. Each group is a `dev` to `main` PR with its own runbook.

### 3. Product decisions needed before code
1. **Who manages an organization created by a CUSTOMER before P4?** The FE shows organizer screens only for `role === "ORGANIZER"`. Options: (a) P3 backend allows CUSTOMER but the FE keeps the create button for ORGANIZER only until P4; (b) the FE gates organizer screens on `/organizations/mine` being non-empty (small FE change, recommended). Which one, and who writes the FE part?
2. **Registration answers 202 with a generic message for an existing verified email.** The "Email already registered" message disappears (no enumeration), and the user only learns by mail. OK? Proposed FE copy: "If this email can be used, we sent a code".
3. **Overwriting an unverified account** also replaces its role/intent and password. Accepted as planned; do you want a cleanup for stale unverified accounts (see `unverified_older_30d` in the SQL below)? Not in P3 unless you say so.
4. **Legacy verify/resend** (no `registrationId`): flag default `true`. When is it switched off, and who watches `legacy_verify`/`legacy_resend`? Proposal: off when both are 0 for 7 days after the new FE is live.
5. **Organization types** (8 values) and their Vietnamese labels, `OFFICIAL_STORE` admin only, default `OTHER`; may an owner change `type` after approval (plan: yes, except `OFFICIAL_STORE`)?
6. **Evidence links**: optional (plan) or required for a new organization? Does the admin see them only, and do they block approval when empty? `contactEmail` default: the account email; verified or not?
7. **Draft merch in PENDING**: cap the number of drafts (for example 20 per PENDING organization)? Images in drafts count against the upload quota (PR E). Embeddings (Gemini) should not run until publish: confirm.
8. **Upload quota** for organizations not ACTIVE: 10 files and 20 MB (plan). Applies to logo, cover, merch and event images alike? REJECTED included? Deleting an image does not give quota back (no delete route today).
9. **Notifications**: admins get in-app only (no email) for `ORG_SUBMITTED`? Owner and managers get in-app + email for approve/reject/suspend/reactivate/archive, including a SYSTEM suspension after an owner ban. The admin's reason text is sent to the owner and managers in the mail: OK?
10. **Bell**: one list mixing buyer and organization notices, or two tabs by type? Retirement date for `/customer/notifications` and `/organizer/notifications` (plan: P6).
11. **FE timing**: PR B needs the new FE immediately; PR F2 and C need FE work too. Order and owner of the FE PRs?

### 4. Read-only SQL for production
`backend/src/main/resources/db/runbooks/p3-precheck-summary.sql` (one statement, one row; tested by `RunbookSqlFeatureTest`). Please run it and send the row. What each number decides:
- `unverified_older_7d`/`_30d`: how many accounts the overwrite rule can reach, and whether decision 3 needs a cleanup.
- `organizers_without_org`, `owners_not_organizer_role` (expected 0): size of the P4 role move and confirmation that no CUSTOMER or ADMIN owns an organization yet.
- `merch_in_non_active_orgs`, `merch_drafts_in_pending_orgs` (expected 0 for the second): baseline for PR D.
- `orgs_with_logo`, `orgs_with_cover`: baseline for PR E.
- `notifications_for_admins` (expected 0), `jobs_pending`, `jobs_dead`, `jobs_email_per_day_max`: health of the outbox P3-F1 builds on and the extra mail volume.

### 5. Risks to keep in mind
- P3-B is the only PR that changes an existing response (201 and 409 to 202). Old clients treat 2xx the same, so it is compatible; the changed message is visible.
- The Render Free plan stops-then-starts: V60 to V65 are additive and fast, no abort path (unlike V58).
- Org-scoped endpoints stop checking the global role in P3-A; their only protection becomes `OrgAccess`. The matrix tests of P2 B already cover non-members, so the PR must keep them running with a CUSTOMER and an ADMIN caller.

## Backlog from P2 C (not scheduled)
- **V59 trigger, UPDATE branch:** when a rename leaves `name_normalized` unchanged (for example only the case changes), the trigger recomputes it with the SQL approximation and overwrites the value the application wrote with the Java `NameNormalizer`. They agree for Vietnamese names; they can differ for other diacritics. Consider filling the column only when it is NULL.
- **Remove the trigger and its function** (`trg_organizations_name_defaults`, `organizations_fill_name_defaults`, `organization_name_fallback`) in P6, once nothing needs to roll back to an image from before P2 C.
- **Admin `nameConflict` flag** in the organization list and the **optional `slug` parameter of `approve`**: both are in the original P2 plan and were left out of PR C.

## Backlog for P5 (members)
- Partial unique index: exactly one OWNER per organization, `CREATE UNIQUE INDEX ... ON organization_members (org_id) WHERE role = 'OWNER'` (the plan already lists it in V70). V56 only has `UNIQUE (org_id, user_id)`, so until then the database does not forbid a second OWNER row; the invariant is held by the code and checked by `OrganizationMembershipFeatureTest` and `p2a-postcheck.sql`. Before creating the index, check that no organization has more than one OWNER (`organizations_without_one_owner` in `p2a-postcheck.sql` counts both cases).
- Move the P1b ban rule from `owner_id` to "OWNER membership" together with transfer-ownership.

## Release #67 (`dev` → `main`) = P0 + P1a (+ fix dependency #68)
- Đi cùng nhau có chủ đích: P1a thuần additive (V53 chỉ `ADD VALUE` và chưa có code nào ghi giá trị mới; V54 chỉ thêm cột có default và bảng mới), nên rollback về `0273aeb` (đầu `main` trước release) vẫn chạy được trên schema mới.
- Chờ: PR #68 (`fix/frontend-deps-security`) vá `cross-spawn` và `react-router` để job "Dependency and secret scans" của #67 qua. Sau khi #68 merge vào `dev`, cập nhật branch #67 để CI chạy lại.
- Runbook release: xem mô tả PR #67.

## Quy tắc từ nay
- **Chỉ merge phase tiếp theo vào `dev` SAU khi phase trước đã lên production và checklist runbook của nó OK.** `dev` là nhánh release: cái gì đã nằm trong `dev` thì sẽ đi theo release kế tiếp.
- Mỗi phase = một branch, một PR vào `dev`, kèm checklist runbook trong mô tả; dừng ở PR, không tự merge.
- Phase sau chỉ bắt đầu khi người phụ trách xác nhận phase trước đã chạy ổn trên production.

## Deploy
- **Backend (Render):** GitHub Actions, job `deploy` trong `.github/workflows/maven.yml` gọi **Deploy Hook** (`secrets.RENDER_DEPLOY_HOOK_URL`) bằng `curl`, chỉ khi **push vào `main`** và sau khi `test`, `frontend_tests`, `security` đều pass; rồi kiểm tra `GET /api/v1/public/campaigns?size=1` (thử lại tối đa 10 lần × 15 giây). Merge vào `main` là deploy ngay.
  - Cần kiểm trong Render dashboard: Auto-Deploy của service phải **tắt** (nếu bật thì mỗi push `main` deploy hai lần). Repo không cho thấy cài đặt này.
  - Gói Free ⇒ stop-then-start, gián đoạn vài phút, **không có instance chạy chồng** (xem quyết định 12 trong `organizer-flow.md`). Migration Flyway chạy khi app khởi động.
- **Frontend (Vercel):** tự deploy từ `main`, độc lập với CI (xem README). `frontend/vercel.json` rewrite `/api/*` sang `https://uitmerch-backend.onrender.com`. FE có thể lên trước backend: FE mới tương thích backend cũ (thiếu `available` được coi là còn hàng).
- Rollback: Render Manual Deploy một commit cũ; Vercel redeploy bản trước. Schema giữ nguyên (migration chỉ additive).

## Phase
| Phase | Trạng thái |
|---|---|
| P0 hardening | Đã merge vào `dev`; nằm trong release #67 |
| P1a schema trạng thái org | Đã merge vào `dev` (#66); nằm trong release #67 |
| P1b state machine | LIVE on production since 2026-12-05T14:49Z (#81, release #82) |
| P2 members, `OrgAccess`, slug/name, quota | Decisions confirmed 2026-12-05; PR A, B1 to B3, C and D merged (D release PR #96 open); P3 prepared, see "P3 preparation" |
