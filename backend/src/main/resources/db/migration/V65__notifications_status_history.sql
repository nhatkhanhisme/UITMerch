-- P3 PR F1: ties an organization notice to the status change that caused it, so delivering it twice
-- (a retry after a crash) cannot write it twice. Rows of other types keep NULL (NULLs are distinct in the unique constraint).
ALTER TABLE notifications ADD COLUMN status_history_id uuid REFERENCES organization_status_history(id) ON DELETE SET NULL;
ALTER TABLE notifications ADD CONSTRAINT uq_notification_status_history UNIQUE (status_history_id, user_id);
