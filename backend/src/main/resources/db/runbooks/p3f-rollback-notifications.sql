-- P3 PR F rollback helper, to run ONLY when the backend is rolled back to a release older than F1.
-- The old image cannot read notification types it does not know (GET /customer/notifications would fail for
-- a user who has one). This removes the organization notices; nothing else is touched. Returns the number of rows deleted.
WITH removed AS (
    DELETE FROM notifications WHERE type::text LIKE 'ORG\_%' ESCAPE '\' RETURNING 1
)
SELECT count(*) AS organization_notices_deleted FROM removed;
