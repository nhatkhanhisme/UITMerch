# P3 PR C release runbook (full `POST /organizations`, open to CUSTOMER)

What ships: **V61** (additive: `organizations.type varchar(30) NOT NULL DEFAULT 'OTHER'`, `contact_email varchar(255)`, `evidence_urls jsonb`), the full create body, creation by a CUSTOMER, admin control of the type, and the frontend that goes with it. Release group 3 (with PR E).

| Change | Detail |
|---|---|
| Who creates | any signed-in user except an ADMIN (403). The caller becomes OWNER whatever the stored role; a CUSTOMER keeps the CUSTOMER role |
| Body | `name`, `description` as before, plus optional `type` (8 values, default `OTHER`), `contactEmail` (default the account email, not verified), `evidenceUrls` (at most 5 https links, 500 characters each, duplicates dropped) |
| Old body | still works; answered with `Deprecation: true` and counted by `uitmerch.deprecated.endpoint{endpoint="POST /organizations without type, contactEmail and evidenceUrls"}` |
| `OFFICIAL_STORE` | a user sending it gets a 400 field error on `type`; an owner cannot move an official store to another type (403); only an admin assigns it: optional `{type}` body of `approve`, or `PATCH /admin/organizations/{id}/type`; both write `admin_audit_log` (`ORGANIZATION_TYPE_CHANGED`, before and after) |
| Owner edit | `PATCH /organizations/{id}` also takes `type`, `contactEmail`, `evidenceUrls` |
| Visibility | `contactEmail` and `evidenceUrls` are only in `OrganizationManageResponse` (owner, admin). The public shape never has them (tested on the public detail and list) |
| Quota | unchanged and now also applies to CUSTOMERs: 5 owned, 1 PENDING, 5 submissions per rolling 24 h |

Frontend (Vercel, same release): the "Đăng ký tổ chức / CLB" form has type, contact email and up to 5 https links; the organizer screen follows `/organizations/mine` (a CUSTOMER with an organization manages it, one without sees the form); the account menu shows "Đăng ký CLB" or "Quản lý tổ chức" to a CUSTOMER; the admin card shows type, contact, evidence links (`rel="noopener noreferrer nofollow"`, new tab) and a type selector. The old frontend keeps working against the new backend (old two-field body).

Known gap until P4: the notification bell still picks its list by the stored role, so a CUSTOMER organizer sees buyer notifications only (F2 unifies the bell).

Rollback target: **`ff53d10`** (P3 group 2, live now). V61 stays applied and the old image ignores the columns. A CUSTOMER who created an organization keeps it and can still manage it (see "Rollback risk").

## Rollback risk
After this release a CUSTOMER can own an organization. P3 group 1 (already live) removed the role check from the organizer routes, so rolling back to `ff53d10` keeps those routes working for them. Rolling back past group 1 (`33d6b52`) would lock them out until the role check returns; do not roll back that far without telling them.

## 1. Before the release (read only)
`backend/src/main/resources/db/runbooks/p3-precheck-summary.sql` (one row). Nothing blocks this release; `orgs_total` is the number of organizations that get type `OTHER`.

## 2. After the deploy
Run `backend/src/main/resources/db/runbooks/p3c-postcheck.sql` (one row): `flyway_version` 61, the three column counts 1, `orgs_without_type` 0, `evidence_rule_violations` 0, `orgs_official_store` 0, `types` all `OTHER` at first.

Smoke test:
- [ ] As a CUSTOMER test account: open "Đăng ký CLB", submit the full form with 2 https links: 201, the organization is PENDING, the account menu now says "Quản lý tổ chức", the dashboard opens with the new organization. Remove the test organization afterwards (admin reject, then archive).
- [ ] As that CUSTOMER: create a second organization: 409 "awaiting review" (quota).
- [ ] As an ADMIN: the card of the PENDING organization shows type, contact and the links; change the type to "Cửa hàng chính thức" and back; `SELECT action, before_state, after_state FROM admin_audit_log WHERE action = 'ORGANIZATION_TYPE_CHANGED'` has two rows.
- [ ] As an ADMIN: `POST /api/v1/organizations` answers 403.
- [ ] `GET /api/v1/public/organizations/{id}` of an ACTIVE organization has no `contactEmail`, `evidenceUrls` or `statusReason`.
- [ ] An existing organizer: dashboard, orders, merch as before. No ERROR in the logs; public API 200.

## 3. Rollback
Redeploy `ff53d10` (Render) and the previous Vercel deployment. No data to repair.
