# P2 PR B1 release runbook (`OrgAccess` and four modules)

What ships: `OrgAccess`, the membership gate, and the first four modules moved onto it: analytics, campaigns, pickup (`verify`, `check-in`) and order history. **No migration.** For an OWNER nothing changes; the gate now reads `organization_members` (V56, live) instead of `organizations.owner_id`. Production has OWNER rows only (no way to create a MANAGER before P5), and every organization has exactly one (post-check of PR A: 38 = 38).

Release = merge this PR into `dev`, then `dev` into `main`. Start only after P2 PR A is confirmed healthy on production (it is).

## 1. Before the deploy
1. Run `p2a-postcheck.sql` once more on production (read only): all three "must be 0" columns are 0 and `members_total = organizations_total`. B1 reads the table, so a missing OWNER row would lock its owner out of those routes.
2. No dump needed (no data change); the last dump is `backend/uitmerch-before-release-p2a.dump`.

## 2. Deploy
Merge to `main`; wait for CI and the deploy job. No Flyway migration runs.

## 3. After the deploy (smoke test, as an organizer who owns an organization)
- [ ] Analytics page loads (`GET /api/v1/organizations/{orgId}/analytics`).
- [ ] Campaign list and a campaign detail open; creating and cancelling a test campaign works on an ACTIVE organization.
- [ ] An order's history tab opens (`.../orders/{orderId}/history`) and its campaign context (`.../campaign-context`).
- [ ] Pickup QR verify and check-in on a READY order work.
- [ ] Another organization's id in the URL still answers 404 "Organization not found for this account."
- [ ] `p2a-postcheck.sql` still all zero. No ERROR in the logs.

## 4. Rollback
Redeploy the previous image (Render Manual Deploy of the commit before this release). No data was changed; the previous image reads `owner_id`. Never roll back below P1a.

## 5. Notes
- Permission model: OWNER has all of `CATALOG_WRITE`, `ORDER_MANAGE`, `ORG_SETTINGS`, `MEMBER_MANAGE`; MANAGER has `CATALOG_WRITE` and `ORDER_MANAGE`. Analytics, campaign list/detail: any member. Campaign create/cancel: `CATALOG_WRITE`. Campaign order context, pickup, order history: `ORDER_MANAGE`.
- A non-member (an ADMIN, another organization's owner, an unknown organization) always gets the same 404. A member without the permission gets 403. While the controllers still have `hasRole('ORGANIZER')` (until P3) an ADMIN is stopped by the role check with 403 before reaching the gate.
- Within one HTTP request the membership is loaded once and cached per user and organization; a new request always reads the database, so removing a member takes effect immediately.
- `PickupService.checkIn` and `verify` still call `OrderService`, which still checks `owner_id` until B3; a MANAGER (none exist yet) would be stopped there. B3 removes that.
