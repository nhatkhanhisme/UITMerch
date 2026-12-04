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
| P1b state machine | Chưa bắt đầu: cần P0 + P1a chạy ổn trên production và FE P1a đã live |
