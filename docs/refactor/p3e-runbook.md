# P3 PR E release runbook (upload limits for organizations that are not ACTIVE)

What ships: **V62** (`organization_uploads`, additive) and a quota on `POST /api/v1/uploads/organizations/{id}/{logo|cover|merch|events}`. Release group 3 (with PR C).

| Organization status | Upload |
|---|---|
| PENDING, REJECTED, SUSPENDED | at most **10 files and 20 MB in total**, counted across every kind (logo, cover, merch, events); beyond it HTTP 409 "has reached its upload limit" |
| ARCHIVED | refused, 409 "An archived organization cannot upload images." |
| ACTIVE | not limited (the 20 uploads per hour per user rate limit stays); every upload is still recorded |

- A slot is **reserved before** the storage call under the organization row lock (two parallel uploads cannot both pass), **confirmed** with the URL after it, and **released** if storage fails. A reservation that was never confirmed (a crash) stops counting after 10 minutes.
- Limits: `app.storage.pending-org.max-files` (10) and `app.storage.pending-org.max-total-bytes` (20971520); no environment change is needed.
- Deleting an image does not give quota back (there is no delete route). An organization that was ACTIVE and is later SUSPENDED is counted from its first recorded upload (rows exist from this release on), so one that uploaded more than 10 files after the release cannot add more while suspended.
- The 409 is the codebase's code for a violated business rule (same as the organization quota); the frontend shows "Tổ chức chưa được duyệt chỉ được tải lên tối đa 10 ảnh (tổng 20 MB)...".
- Avatar uploads (`/uploads/avatar`) are not counted.

Rollback target: the release before this one (see the release PR). V62 stays applied; the old image ignores the table, and the quota disappears with it.

## 1. Before the release (read only)
`backend/src/main/resources/db/runbooks/p3-precheck-summary.sql` (`orgs_with_logo` 37 and `orgs_with_cover` 2 on 2026-12-07 are the baseline: those files are not recorded, so existing organizations start at 0).

## 2. After the deploy
Run `backend/src/main/resources/db/runbooks/p3e-postcheck.sql` (one row): `flyway_version` 62, `uploads_table` 1, `uploads_reserved` 0, `uploads_reserved_stale` 0, `orgs_not_active_over_limit` 0.

Smoke test:
- [ ] On a PENDING test organization (or the real PENDING one): upload a logo, a cover and a merch image: 200 each; `SELECT kind, status, size_bytes FROM organization_uploads WHERE org_id = '<id>'` shows three CONFIRMED rows.
- [ ] Upload until the 11th file: 409 with the limit message; the frontend shows the Vietnamese text.
- [ ] An ACTIVE organization uploads a merch image: 200 and a recorded row.
- [ ] No ERROR in the logs; public API 200.

## 3. Rollback
Redeploy the previous image. No data to repair.
