# P3 PR B release runbook (unified registration and registrationId)

What ships: **V60** (`users.registration_id uuid NULL`, additive), one registration path, `registrationId` on verify and resend, and the new frontend that sends it. Release group 2.

| Endpoint | Before | After |
|---|---|---|
| `POST /auth/register`, `POST /auth/register/organizer` (deprecated alias, `Deprecation` header) | 201, or 409 for an existing email | **202**, same message and shape (`data.registrationId`) for a new, an unverified and a verified email |
| `POST /auth/verify-email`, `POST /auth/resend-otp` | email + code | also an optional `registrationId`; a wrong id is the generic "Invalid email or OTP code" (verify) or a silent no-op (resend) and never counts as an OTP attempt |
| `POST /auth/login`, unverified account | 403, message only | 403 with `data.registrationId` (only for the right password) |

- An unverified, active CUSTOMER/ORGANIZER account that is registered again is **overwritten** (password, name, phone, address, role, new id, `auth_version` + 1, new OTP). A verified, deactivated or ADMIN account is never changed; a verified owner gets a "someone tried to register" mail.
- Requests without an id keep working while `app.auth.accept-legacy-verify` is true (default) and move the counters `uitmerch.auth.legacy_verify` and `uitmerch.auth.legacy_resend`. **Known residual risk:** an old client that sends no id is still exposed to "victim registers, attacker overwrites, victim types the attacker's code". The new frontend closes it; the flag goes off in P6 once both counters stay at 0 for 7 days.
- Frontend (same release, Vercel from `main`): stores the id from the 202 and from the 403 of login, sends it with verify and resend, shows the copy "Nếu email hợp lệ, mã xác minh đã được gửi. Nếu bạn đã có tài khoản, hãy đăng nhập hoặc dùng Quên mật khẩu." The new frontend also works against the old backend (no id, same flow as before).

Rollback target: **`8cfbc81`** (P3 group 1, live now). V60 stays applied; the old image ignores the column. Roll the frontend back on Vercel too if the old backend is restored (the old backend answers 201/409 again).

## 1. Before the release (read only)
Run `backend/src/main/resources/db/runbooks/p3-precheck-summary.sql`: `unverified_total` (4 on 2026-12-07) are the accounts the overwrite rule can reach.

## 2. After the deploy
Run `backend/src/main/resources/db/runbooks/p3b-postcheck.sql` (one row): `flyway_version` 60, `registration_id_column` 1, `verified_with_registration_id` 0, `unverified_admins` 0.

Smoke test:
- [ ] Register a new test email on the site: 202, the form shows the new copy, the code mail arrives, verifying logs the account in. Delete the test account afterwards.
- [ ] Register the same email again before verifying: 202, a new code arrives; the old code no longer works with the old id.
- [ ] Register the email of an existing verified account: 202 and the same copy; the account is unchanged and its owner receives the notice mail.
- [ ] Log in with an unverified account: the verification form opens and the code can be resent.
- [ ] No ERROR in the logs; public API 200; `/api/v1/actuator` counters `legacy_verify` and `legacy_resend` visible (they stay near 0 once the new frontend is cached).

## 3. Rollback
Redeploy `8cfbc81` on Render and the previous deployment on Vercel. No data to repair (V60 is additive).
