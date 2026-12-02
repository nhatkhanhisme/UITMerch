# Trạng thái release

Cập nhật lần cuối: 2026-12-02. Kế hoạch refactor organizer: [`docs/refactor/organizer-flow.md`](docs/refactor/organizer-flow.md).

## Đang chờ
- **Release P0 (PR #67, `dev` → `main`)** đang **chờ PR sửa dependency frontend** (`fix/frontend-deps-security`).
  CI của #67 fail ở job "Dependency and secret scans" do 3 advisory mới công bố ngày 2026-12-01 (không liên quan code P0):
  `cross-spawn` GHSA-ghv9-86vm-4v8m, `react-router` GHSA-2rq8-3rm6-2w8f và GHSA-qhgm-jj2j-75wj.
  Sau khi PR sửa dependency merge vào `dev`, #67 cần chạy lại CI (cập nhật branch) rồi mới deploy.
- `dev` hiện đã chứa cả **P1a** (PR #66, đã merge). Release #67 sẽ mang P1a theo; xem lại trước khi merge vào `main`
  nếu muốn P0 lên production riêng.

## Phase
| Phase | Trạng thái |
|---|---|
| P0 hardening | Đã merge vào `dev`; chờ release (#67) |
| P1a schema trạng thái org | Đã merge vào `dev` (#66); chưa ra production |
| P1b state machine | Chưa bắt đầu (cần P0 chạy ổn trên production và FE P1a đã live) |
