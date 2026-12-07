# P3 PR A release runbook (remove `hasRole('ORGANIZER')` from organization-scoped routes)

What ships: `@PreAuthorize("hasRole('ORGANIZER')")` becomes `isAuthenticated()` on every organization-scoped route of `MerchController`, `EventController`, `OrganizerOrderController`, `OrderHistoryController`, `CampaignController`, `CampaignContextController`, `PickupController`, `AnalyticsController`, `ImageUploadController` (organization uploads) and, in `OrganizationController`, `PATCH /{id}`, `POST /{id}/resubmit` and `GET /mine`. **No migration, no schema change, no new endpoint.**

- The only gate left on these routes is `OrgAccess` (P2 B): 404 for every non-member (ADMIN, CUSTOMER, owner of another organization), 403 for a member without the permission. The stored role no longer matters.
- Visible change for users today: none. Every organizer in production still has the ORGANIZER role and a membership. Two answers change: an ADMIN or a CUSTOMER calling an organization route now gets the gate's 404 instead of 403; `GET /organizations/mine` answers 200 (empty list) for them.
- Left on purpose: `POST /organizations` keeps `hasRole('ORGANIZER')` until PR C (it adds the explicit ADMIN refusal); `OrganizerNotificationController` is user-scoped (no organization gate) and moves to the unified API in F2.
- Tests: `OrgScopedAccessMatrixFeatureTest` runs every route as OWNER, MANAGER, CUSTOMER MANAGER (passes), other owner, organizer, CUSTOMER and ADMIN non-members (404); `organizationProfileRoutesFollowMembershipNotTheStoredRole` covers a CUSTOMER-owned organization.

Rollback target: **`33d6b52`** (P2 D release, live now). Code only; redeploy it, nothing to repair.

## 1. Before the release (read only)
Run `backend/src/main/resources/db/runbooks/p3-precheck-summary.sql` (one row). `owners_not_organizer_role` must be 0 (it was 0 on 2026-12-07). Nothing else gates this release.

## 2. After the deploy (smoke test)
- [ ] An existing organizer (ORGANIZER role): dashboard, order list, merch list, `/organizations/mine`: all 200 as before.
- [ ] An ADMIN calling `GET /api/v1/organizations/{any id}/merchs`: 404 "Organization not found for this account.".
- [ ] A CUSTOMER account that is not a member: same 404. `GET /organizations/mine`: 200 with `[]`.
- [ ] No ERROR in the logs; public API 200.

## 3. Rollback
Redeploy `33d6b52`. No data to repair.
