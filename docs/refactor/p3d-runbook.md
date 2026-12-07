# P3 PR D release runbook (draft merch while the organization is PENDING)

What ships: an organization that is PENDING can prepare DRAFT merch. **No migration, no schema change, no new endpoint.**

| Organization status | Create draft merch | Edit draft merch | Publish |
|---|---|---|---|
| PENDING | yes, at most 20 DRAFT items (409 beyond; ARCHIVED items do not count) | yes | no (400 "must be ACTIVE to publish merch") |
| ACTIVE | yes, no cap | yes | yes |
| REJECTED, SUSPENDED, ARCHIVED | no (400) | no (400) | no |

- `OrganizationStatus.allowsDraftCatalog()` is PENDING or ACTIVE. Editing or archiving a PUBLISHED or ARCHIVED item keeps its old rules (a SUSPENDED organization can still restock and archive; the new check only blocks DRAFT items and a request that sets `status = DRAFT`).
- The cap is `app.merch.max-drafts-pending` (default 20). The organization row is locked while the count runs, so two parallel creates cannot both pass.
- Embeddings (Gemini): a draft of an organization that is not ACTIVE is not embedded; it is embedded when its owner publishes it after approval (`updateMerch` is the only path that sets PUBLISHED and it embeds). A PUBLISHED item is embedded on every edit, also while SUSPENDED, so nothing is stale after reactivation.
- Nothing becomes public: every public query still requires `organizations.status = ACTIVE` and `merch_items.status = PUBLISHED` (`OrganizationNotActiveInvariantFeatureTest`). **Signal change:** "an organization has merch" no longer means "it was ACTIVE once" (V55 is long applied; nothing depends on it).

Rollback target: **the release before this one** (see the release PR). Code only. Draft merch created while PENDING stays in the table; the old code ignores them (it only refuses to create new ones) and they stay hidden.

## 1. Before the release (read only)
`backend/src/main/resources/db/runbooks/p3-precheck-summary.sql`: `merch_drafts_in_pending_orgs` was 0 on 2026-12-07 (baseline).

## 2. After the deploy (smoke test)
- [ ] A PENDING organization (the one PENDING organization in production, or a test one): create a merch item: 201, status DRAFT; it does not appear in `/api/v1/public/merch`.
- [ ] Same organization, set the item to PUBLISHED: 400.
- [ ] An ACTIVE organization: create, publish, public listing: as before.
- [ ] No ERROR in the logs; public API 200.

## 3. Rollback
Redeploy the previous image. Optional cleanup of drafts in organizations that were never approved: `SELECT count(*) FROM merch_items m JOIN organizations o ON o.id = m.org_id WHERE o.status = 'PENDING'` (read only, the maintainer decides).
