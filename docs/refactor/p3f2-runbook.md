# P3 PR F2 release runbook (unified notifications)

What ships: `/api/v1/notifications` (list, `unread-count`, `stream`, `{id}/read`, `read-all`) for every signed-in user, the notification bell on the unified API, and the old routes as deprecated aliases. **No migration.** Release group 4 (with PR F1).

| Route | Before | After |
|---|---|---|
| `/api/v1/notifications/**` | did not exist | any signed-in user (CUSTOMER, ORGANIZER, ADMIN); one merged list, newest first; only the caller's own rows |
| `/api/v1/customer/notifications/**` | `hasRole('CUSTOMER')` | unchanged role check, **deprecated**: `Deprecation: true`, `Link` to the successor, counted by `uitmerch.deprecated.endpoint` |
| `/api/v1/organizer/notifications/**` | `hasRole('ORGANIZER')` | `isAuthenticated()` (a CUSTOMER who owns an organization can use it), **deprecated** the same way |

- This removes the last `hasRole('ORGANIZER')` from the code, the entry condition of P4.
- A CUSTOMER who owns or manages an organization now sees buyer notices, order notices (`NEW_ORDER`) and organization notices (from F1) in one bell; admins get a bell too (`ORG_SUBMITTED`).
- Where a notice leads depends on its type: `NEW_ORDER` opens the organizer orders tab, other order notices the buyer order page, `ORG_SUBMITTED` the admin screen, other `ORG_*` notices the organizer dashboard of that organization.
- The old routes go away in P6 once `uitmerch.deprecated.endpoint{endpoint="/api/v1/customer/notifications"}` and the organizer one stay at 0 (an old cached frontend still uses them).

**Frontend and backend order:** the new frontend calls `/api/v1/notifications`, which the previous backend (`90ba60d`) does not have, so for the few minutes between the Vercel deploy and the Render deploy the bell shows nothing (the request answers 404 and is ignored); nothing else is affected. The old frontend keeps working against the new backend through the aliases.

Rollback target: **`90ba60d`** (P3 group 3). If F1 shipped in the same release, also follow the rollback steps of `p3f1-runbook.md`. Roll the frontend back on Vercel too.

## 1. Before the release
Nothing to run (no schema or data change).

## 2. After the deploy
Smoke test:
- [ ] A CUSTOMER: the bell opens, the unread count matches the list, marking one read and "mark all read" work.
- [ ] An organizer (existing, ORGANIZER role): a new order shows in the bell and opens the organizer orders tab.
- [ ] An ADMIN: the bell appears; register a test organization as another user and the admin sees "Có đăng ký tổ chức chờ duyệt" (needs F1), which opens the admin screen.
- [ ] `GET /api/v1/customer/notifications` with a customer token still answers 200 and carries `Deprecation: true`.
- [ ] No ERROR in the logs; public API 200.

## 3. Rollback
Redeploy `90ba60d` and the previous Vercel deployment. No data to repair.
