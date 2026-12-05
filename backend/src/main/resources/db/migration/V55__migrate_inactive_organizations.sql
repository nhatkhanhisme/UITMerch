-- P1b: move every legacy INACTIVE organization to the new lifecycle.
--   * has any order OR any merch item (any status) -> SUSPENDED (it was ACTIVE once; keep its data reachable)
--   * otherwise                                    -> REJECTED  (it never sold anything; the owner can resubmit)
-- One MIGRATION history row per organization. Idempotent: it only touches rows that are still INACTIVE, so a re-run
-- (for example after a rollback to P1a and a second deploy) is safe. The INACTIVE value stays in the PG enum.
-- Needs V53 committed first (it adds the enum values used here).
DO $$
DECLARE
    suspended_count integer;
    rejected_count  integer;
BEGIN
    WITH target AS (
        SELECT o.id,
               (EXISTS (SELECT 1 FROM orders x WHERE x.org_id = o.id)
                OR EXISTS (SELECT 1 FROM merch_items m WHERE m.org_id = o.id)) AS had_activity
        FROM organizations o
        WHERE o.status = 'INACTIVE'
    ), moved AS (
        UPDATE organizations o
        SET status = CASE WHEN t.had_activity THEN 'SUSPENDED'::organization_status ELSE 'REJECTED'::organization_status END,
            status_reason = CASE WHEN t.had_activity
                THEN 'Gian hàng tạm ngừng hoạt động. Vui lòng liên hệ quản trị viên để biết chi tiết.'
                ELSE 'Dữ liệu cũ, vui lòng nộp lại đơn' END,
            status_changed_at = now(),
            version = o.version + 1,
            updated_at = now()
        FROM target t
        WHERE o.id = t.id AND o.status = 'INACTIVE'
        RETURNING o.id, o.status, o.status_reason, o.status_changed_at
    ), logged AS (
        INSERT INTO organization_status_history (org_id, from_status, to_status, reason, source, actor_id, created_at)
        SELECT id, 'INACTIVE', status, status_reason, 'MIGRATION', NULL, status_changed_at FROM moved
        RETURNING to_status
    )
    SELECT count(*) FILTER (WHERE to_status = 'SUSPENDED'), count(*) FILTER (WHERE to_status = 'REJECTED')
    INTO suspended_count, rejected_count
    FROM logged;

    RAISE NOTICE 'V55: % INACTIVE organizations -> SUSPENDED, % -> REJECTED', suspended_count, rejected_count;
END $$;
