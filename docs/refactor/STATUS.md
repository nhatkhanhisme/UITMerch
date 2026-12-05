# Trạng thái refactor organizer flow

Cập nhật lần cuối: 2026-12-04. Kế hoạch đầy đủ: [`organizer-flow.md`](organizer-flow.md). Đọc cả hai file này trước khi làm việc trên refactor.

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

## P1b in progress (branch `feature/organization-p1b-state-machine`, from `dev` 5dd7c28)
Updated 2026-12-05. Written in English (repository content). A new session can resume from this section.

**Entry check**
- CONFIRMED by the maintainer (2026-12-05): P1a live on production since 2026-12-04T04:19Z, Flyway V51 to V54 success, no ERROR logs since; the P1a FE is READY on Vercel production (commit 427cf32). The only entry item left is running the pre-check SQL right before the P1b release.
- #67 (P0 + P1a) merged into `main` on 2026-12-04; hotfix #79 is in `main` and `dev` (#80).
- Needs production data, to be run by the maintainer (read-only SQL in `backend/src/main/resources/db/runbooks/`: `p1b-precheck-summary.sql` returns one row, `p1b-precheck.sql` has the detail): `count(REJECTED|SUSPENDED|ARCHIVED) = 0`, number of `INACTIVE` organizations with/without orders or merch, P1a FE live.
- Worktree cleanup: `UITMerch-hotfix` removed (branch fully contained in `origin/dev`). `UITMerch-ops-hardening` KEPT: branch `security/operations-hardening` is pushed but has 3 commits not merged (PR #63 is open).

**Plan for this branch (one commit per module, tests first)**
1. Domain state machine on `OrganizationStatus` / `Organization` (409 on a wrong transition, `INACTIVE` is legacy and frozen).
2. Admin action endpoints (`approve|reject|suspend|reactivate|archive`), `status-history`, ARCHIVED guard, `popular-merch` evict.
3. Deprecated `PATCH /status` becomes an adapter; the cascade that archived merch is removed.
4. `POST /organizations/{id}/resubmit`; ARCHIVED blocks owner edits.
5. Banning an owner suspends their ACTIVE organizations (same transaction, history, audit).
6. V55 (idempotent) + tested on a production-like fixture; rollback script.
7. Runbook + CLAUDE.md numbers.

**Done (branch commits, all green: backend 343 tests on PostgreSQL, frontend build + 110 tests):**
state machine in the domain; admin action endpoints + `status-history`; deprecated PATCH adapter; cascade archive removed; resubmit + ARCHIVED blocks owner edits; banning an owner suspends their ACTIVE organizations; `deleteMerch` evicts `popular-merch`; V55 + pre-check and rollback SQL (`backend/src/main/resources/db/runbooks/`); runbook `docs/refactor/p1b-runbook.md`.

**Decisions taken by the agent**
- Any PATCH pair outside the four old ones (including targets `REJECTED`/`SUSPENDED`/`ARCHIVED`/`PENDING`) is a 409 (the P1a 400 for new values ended with P1a).
- `approve` only from PENDING and `reactivate` only from SUSPENDED (both end in ACTIVE; the table alone would let each start from the other's status).
- Reasons on reject/suspend/archive are trimmed; Vietnamese default reasons for the adapter and for the owner-ban suspension (names the owner's full name, falling back to email).
- Owner-ban history row: source `SYSTEM`, actor = the admin who deactivated.
- Test fixtures set organization status by SQL (`BackendFeatureTest.withStatus`) because they need states the machine forbids.
- ARCHIVED guard failures are 409 (business rule), not 400.
- Owner edits stay allowed for every status except ARCHIVED (INACTIVE included, until V55 runs).

**Open questions / for the maintainer**
- Run `p1b-precheck-summary.sql` on production right before the release (`must_be_zero` must be 0).
- Admin FE still calls the deprecated PATCH; it works, but a UI for reject/suspend reasons and `status-history` is not part of this PR.
- `UITMerch-ops-hardening` worktree kept: PR #63 is still open.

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
| P1b state machine | PR open into `dev` (branch `feature/organization-p1b-state-machine`); do not merge until the entry check above is confirmed |
