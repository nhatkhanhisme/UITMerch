# P3 PR F1 release runbook (organization notices through the outbox, background job hardening)

What ships: **V63, V64, V65** (additive), the `ORG_NOTICE` outbox job, in-app notices and mails for every organization status change, `background_jobs.dedupe_key` and `last_error`, a cleanup of DEAD jobs that really runs, and a retry of the Maven resolve in the dependency scan. Release group 4 (with PR F2).

| Event | In-app notice | Mail |
|---|---|---|
| Submit or resubmit (to PENDING) | every active ADMIN (`ORG_SUBMITTED`) | the submitter (confirmation); **no mail to admins** |
| Approve, reject, suspend (also the owner-ban suspension by the system), reactivate, archive | the OWNER and every MANAGER (`ORG_APPROVED`, `ORG_REJECTED`, `ORG_SUSPENDED`, `ORG_REACTIVATED`, `ORG_ARCHIVED`) | the OWNER only, with the admin's reason |

- The `ORG_NOTICE` job is queued **in the same transaction** as the status change (create, resubmit, the five admin actions, the deprecated `PATCH /admin/organizations/{id}/status` adapter, the owner-ban suspension). A change that is refused or rolled back queues nothing. V55 (SQL) does not queue anything.
- Delivery may run twice (a crash, a retry): in-app notices are unique per `(status_history_id, user_id)` and each mail is queued under `ORG_NOTICE:<change>:<user>`, so nothing is duplicated.
- Deactivated accounts get neither a notice nor a mail. Mail volume: at most a few per status change (production sent at most 2 mails a day before this).
- `last_error` stores the exception class name only. DEAD jobs are removed after 14 days, DONE ones after 30; the cleanup runs hourly and at startup.
- **Cleanup bug fixed:** the old nightly cleanup passed an `Instant` for a `LocalDateTime` column, so the query threw and never deleted anything; that is why 104 DEAD jobs from October (102 EMBEDDING, 2 EMAIL) were still there. **The first start after this release deletes them** (they are DEAD, have no payload, and are older than 14 days). They were not retried and will not be.
- Dependency scan: the Maven resolve is retried up to 3 times (15 s, 30 s); a persistent failure still fails the scan.

Rollback target: **`90ba60d`** (P3 group 3, live now). V63 to V65 stay applied.

## Rollback risk
A release older than F1 cannot read the `ORG_*` notification types: `GET /customer/notifications` or `/organizer/notifications` would fail for a user who has one. Before or right after a rollback run `backend/src/main/resources/db/runbooks/p3f-rollback-notifications.sql` (one statement; deletes the `ORG_*` notices only and returns how many). Queued `ORG_NOTICE` jobs fail five times in an old image ("Unknown job kind") and end DEAD; nothing else is affected.

## 1. Before the release (read only)
`p3-precheck-summary.sql` (`jobs_pending` 0 and `jobs_dead` 104 on 2026-12-07).

## 2. After the deploy
Wait one minute (the startup cleanup), then run `backend/src/main/resources/db/runbooks/p3f1-postcheck.sql` (one row): `flyway_version` 65, the three column counts 1, `jobs_dead` 0, `org_notice_jobs_open` 0, `org_notice_jobs_dead` 0, `changes_without_notice` 0.

Smoke test:
- [ ] Register a test organization as a test CUSTOMER: within seconds every active admin has an "Có đăng ký tổ chức chờ duyệt" notice (the bell reads it after F2), the test user receives the confirmation mail, the admins receive no mail, `SELECT kind, state, last_error FROM background_jobs ORDER BY created_at DESC LIMIT 5` shows `ORG_NOTICE` and `EMAIL` DONE.
- [ ] As an admin approve it: the owner gets the notice and the mail; reject another test organization with a reason: the mail contains the reason.
- [ ] `p3f1-postcheck.sql` again: `changes_without_notice` 0.
- [ ] No ERROR in the logs; public API 200. Remove the test organizations afterwards.

## 3. Rollback
Redeploy `90ba60d` (and the previous Vercel deployment if F2 shipped in the same release), then run `p3f-rollback-notifications.sql`.
