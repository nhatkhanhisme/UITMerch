# P2 PR D release runbook (organization quota)

What ships: a per-user limit on how many organizations one user may submit. **No migration, no schema change, no new endpoint.**

| Rule | Limit | Counted from |
|---|---|---|
| Organizations owned at the same time | 5 | OWNER membership, status PENDING, ACTIVE or SUSPENDED (REJECTED and ARCHIVED hold no slot) |
| Organizations awaiting review | 1 | OWNER membership, status PENDING |
| Submissions per rolling 24 hours | 5 | `organization_status_history` rows with `to_status = PENDING` and `actor_id` = the user (creation and resubmit) |

- Applies to `POST /api/v1/organizations` and `POST /api/v1/organizations/{id}/resubmit` (when the organization is REJECTED; a resubmit of another status keeps its state-machine 409).
- **Grandfathering:** existing organizations are never changed. A user above a limit keeps everything and only cannot submit one more until they are under it.
- A refused request is **HTTP 409** with a distinct message ("awaiting review", "at most 5 organizations", "submitted 5 organizations today"). 409 is the codebase's code for a violated business rule; 429 stays for the anonymous per-IP throttle (`RateLimiterService`, with `Retry-After`). The check order is: pending, owned, daily.
- Two parallel requests by one user are serialized by a lock on the user row (`UserRepository.findLockedById`), taken before any organization row is locked (the same order as banning an owner), so the counts cannot both pass. Covered by parallel tests.
- Limits are configurable: `app.organization.quota.max-owned` (5), `max-pending` (1), `max-submissions-per-day` (5). No environment change is needed.

Rollback target: **`7954a9a`** (P2 C release, live now). The change is code only, so a Render Manual Deploy of `7954a9a` is enough; nothing in the schema or data depends on it.

## 1. Before the release
Run `p2d-quota-report.sql` (read only, in `backend/src/main/resources/db/runbooks/`). Empty result: nobody is at a limit. Rows: those users are grandfathered and will get a 409 on their next submission until they are under the limit; the earlier pre-check showed `owners_over_max_owned = 0` and `owners_with_many_pending = 0`.

## 2. After the deploy (smoke test)
- [ ] As an organizer with no PENDING organization: create an organization: 201.
- [ ] Immediately create another one: 409 "awaiting review". Clean up the test organization afterwards (admin reject or delete by the maintainer).
- [ ] Reject the test organization as admin, then `resubmit` it as its owner: 200 (one PENDING slot free again).
- [ ] An existing organizer (ACTIVE organizations) can still edit, list `/organizations/mine`, manage orders and merch: no change.
- [ ] No ERROR in the logs; public API 200.

## 3. Rollback
Redeploy `7954a9a`. No data to repair.
