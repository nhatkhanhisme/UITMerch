# P2 B1 + B2 + B3 combined release runbook (membership gate everywhere)

What ships (three PRs, one release, **no migration**): `OrgAccess`, the membership gate, now used by every organizer route.
- B1 (#88): analytics, campaigns, pickup, order history.
- B2 (#89): merch, events.
- B3 (this PR): orders and pickup schedules, organization profile edit and resubmit, image uploads, `GET /organizations/mine`, order notifications, and the removal of `getOwnOrganizationEntity`.

For an OWNER nothing changes; the gate reads `organization_members` (V56, live) instead of `organizations.owner_id`. Production has OWNER rows only, one per organization (post-check of PR A: 38 = 38). **Rollback target: `a12a4e2`** (the P2 PR A release, live now).

Release = merge B3 into `dev`, then `dev` into `main`. SQL files are in `backend/src/main/resources/db/runbooks/`.

## 1. Before the deploy
1. Run `p2a-postcheck.sql` on production (read only, one row): `organizations_without_one_owner = 0`, `owner_member_differs_from_owner_id = 0`, `members_not_owner = 0`, `members_total = organizations_total`. Every route now reads the table: an organization without its OWNER row would lock its owner out of everything.
2. No dump needed (no data change). The last dump is `backend/uitmerch-before-release-p2a.dump`.

## 2. Deploy
Merge to `main`; wait for CI and the deploy job. No Flyway migration runs. Deploy in a quiet hour (stop-then-start).

## 3. After the deploy (smoke test as an organizer who owns an organization)
- [ ] Organizer dashboard loads: `GET /api/v1/organizations/mine` lists the organization(s) and each item has `myRole: "OWNER"`.
- [ ] Orders: list, open one, change its status, cancel a test order, create a pickup schedule with a test order, list schedules and the orders of a schedule.
- [ ] Pickup QR verify and check-in on a READY order; order history tab; campaign context of an order.
- [ ] Merch: list, create, edit, delete a test item. Events: list, create, attach and detach merch, delete a test event.
- [ ] Campaigns: list, detail, create and cancel a test campaign. Analytics page loads.
- [ ] Edit the organization profile (description) and upload a logo.
- [ ] A new test order produces the in-app notification and the SSE event for the owner; cancelling it emails the owner once.
- [ ] Another organization's id in any of those URLs answers 404 "Organization not found for this account."; an order id of another organization in a pickup-schedule request answers 404 (it used to be 400).
- [ ] `p2a-postcheck.sql` still all zero; no ERROR in the logs.

## 4. Rollback
Redeploy `a12a4e2` (Render Manual Deploy). No data was changed; that image checks `owner_id`. Never roll back below P1a.

## 5. What changed for users and clients
- Permissions (in code, `OrganizationMemberRole`): OWNER has `CATALOG_WRITE`, `ORDER_MANAGE`, `ORG_SETTINGS`, `MEMBER_MANAGE`; MANAGER has `CATALOG_WRITE` and `ORDER_MANAGE`. Reads (lists, details, analytics, campaigns, events, merch) need membership only.
- Not a member (an ADMIN, another organization's owner, an unknown id): always the same 404. A member without the permission: 403. While controllers keep `hasRole('ORGANIZER')` (until P3) an ADMIN is stopped with 403 by the role check.
- `GET /api/v1/organizations/mine` follows membership and each item has `myRole` (additive field).
- Creating a pickup schedule with another organization's order id answers 404 like an unknown id (was 400).
- New and cancelled order notices (in-app and SSE) go to every member with `ORDER_MANAGE`, read at send time; the cancel email goes to the OWNER only.
- Profile edit, resubmit: the gate decides who may, then the row is reloaded under a lock; the entity from the gate is a detached snapshot and is never saved.
- No MANAGER can exist in production before P5 (no invitations), so these rules are exercised by tests and fixtures only until then.

## 6. Where `owner_id` is still used (after B3), and why
| Place | Why it stays |
|---|---|
| `OrganizationService.createOrganization`, `DevDataInitializer.saveOrg` | Dual write of `owner_id` and the OWNER row (invariant tested by `OrganizationMembershipFeatureTest`). `owner_id` becomes `created_by` in P6. |
| `AdminOrgService.suspendOrganizationsOfDeactivatedOwner` via `OrganizationRepository.findIdsByOwnerIdAndStatus` | The ban rule of P1b; moves to "OWNER membership" with transfer-ownership in P5 (decision of 2026-12-05). Same set until a transfer exists. |
| `Organization.ownerId` (entity), `OrganizationResponse.ownerId`, `OrganizationManageResponse.ownerId` | Column and API field kept for clients; hiding it from the public response is backlog. |
| `ownerId` as a parameter name in services (`OrderService`, `MerchService`, ...) | It is the acting user's id passed to `OrgAccess`; no owner check is made with it. A rename is cosmetic backlog. |
