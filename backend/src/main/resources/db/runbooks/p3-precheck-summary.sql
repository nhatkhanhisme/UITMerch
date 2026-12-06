-- P3 preparation checks. READ ONLY, ONE statement, ONE row (the Supabase SQL editor shows only the last statement).
-- Nothing here blocks a deploy; the numbers size the P3 work and the product decisions in STATUS.md ("P3 preparation").
--   flyway_version                  highest applied migration (expected 59)
--   users_customer / _organizer / _admin   accounts by stored role
--   users_inactive                  deactivated accounts
--   unverified_total                accounts that never verified their email
--   unverified_older_7d / _30d      of those, created more than 7 / 30 days ago. P3 registration OVERWRITES an unverified
--                                   account when someone registers its email again, so these are the accounts that rule can reach.
--   organizers_without_org          role ORGANIZER with no OWNER membership (they keep the role until P4)
--   owners_not_organizer_role       users that own an organization but whose stored role is not ORGANIZER (expected 0 today)
--   orgs_total, orgs_pending, orgs_rejected   organizations (any status / PENDING / REJECTED)
--   merch_in_non_active_orgs        merch rows whose organization is not ACTIVE (today only from the old INACTIVE cascade;
--                                   after P3 PENDING organizations may hold drafts, so V55's "has merch => was ACTIVE" signal ends)
--   merch_drafts_in_pending_orgs    merch rows of PENDING organizations (expected 0 before P3)
--   orgs_with_logo, orgs_with_cover organizations that already uploaded images (baseline for the upload quota)
--   notifications_total, notifications_for_admins   in-app notifications; admins have none today (the bell is CUSTOMER/ORGANIZER only)
--   jobs_pending, jobs_dead         background_jobs waiting / given up (the outbox P3 builds on)
--   jobs_email_per_day_max          highest number of EMAIL jobs created on one day (sizes the extra org-notice mail)
SELECT
    (SELECT max(version::int) FROM flyway_schema_history WHERE success AND version ~ '^[0-9]+$') AS flyway_version,
    (SELECT count(*) FROM users WHERE role = 'CUSTOMER') AS users_customer,
    (SELECT count(*) FROM users WHERE role = 'ORGANIZER') AS users_organizer,
    (SELECT count(*) FROM users WHERE role = 'ADMIN') AS users_admin,
    (SELECT count(*) FROM users WHERE NOT is_active) AS users_inactive,
    (SELECT count(*) FROM users WHERE NOT is_verified) AS unverified_total,
    (SELECT count(*) FROM users WHERE NOT is_verified AND created_at < now() - interval '7 days') AS unverified_older_7d,
    (SELECT count(*) FROM users WHERE NOT is_verified AND created_at < now() - interval '30 days') AS unverified_older_30d,
    (SELECT count(*) FROM users u WHERE u.role = 'ORGANIZER'
        AND NOT EXISTS (SELECT 1 FROM organization_members m WHERE m.user_id = u.id AND m.role = 'OWNER')) AS organizers_without_org,
    (SELECT count(DISTINCT m.user_id) FROM organization_members m JOIN users u ON u.id = m.user_id
        WHERE m.role = 'OWNER' AND u.role <> 'ORGANIZER') AS owners_not_organizer_role,
    (SELECT count(*) FROM organizations) AS orgs_total,
    (SELECT count(*) FROM organizations WHERE status = 'PENDING') AS orgs_pending,
    (SELECT count(*) FROM organizations WHERE status = 'REJECTED') AS orgs_rejected,
    (SELECT count(*) FROM merch_items i JOIN organizations o ON o.id = i.org_id WHERE o.status <> 'ACTIVE') AS merch_in_non_active_orgs,
    (SELECT count(*) FROM merch_items i JOIN organizations o ON o.id = i.org_id WHERE o.status = 'PENDING') AS merch_drafts_in_pending_orgs,
    (SELECT count(*) FROM organizations WHERE logo_url IS NOT NULL AND logo_url <> '') AS orgs_with_logo,
    (SELECT count(*) FROM organizations WHERE cover_url IS NOT NULL AND cover_url <> '') AS orgs_with_cover,
    (SELECT count(*) FROM notifications) AS notifications_total,
    (SELECT count(*) FROM notifications n JOIN users u ON u.id = n.user_id WHERE u.role = 'ADMIN') AS notifications_for_admins,
    (SELECT count(*) FROM background_jobs WHERE state IN ('PENDING', 'PROCESSING')) AS jobs_pending,
    (SELECT count(*) FROM background_jobs WHERE state = 'DEAD') AS jobs_dead,
    (SELECT coalesce(max(c), 0) FROM (SELECT count(*) AS c FROM background_jobs WHERE kind = 'EMAIL'
        GROUP BY created_at::date) d) AS jobs_email_per_day_max;
