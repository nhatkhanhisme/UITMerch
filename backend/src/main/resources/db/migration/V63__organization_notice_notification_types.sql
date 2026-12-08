-- P3 PR F1: in-app notification types for organization status changes (see OrganizationNoticeService).
-- Additive. A previous image cannot map these values: the rollback runbook deletes the ORG_* rows first.
ALTER TYPE notification_type ADD VALUE IF NOT EXISTS 'ORG_SUBMITTED';
ALTER TYPE notification_type ADD VALUE IF NOT EXISTS 'ORG_APPROVED';
ALTER TYPE notification_type ADD VALUE IF NOT EXISTS 'ORG_REJECTED';
ALTER TYPE notification_type ADD VALUE IF NOT EXISTS 'ORG_SUSPENDED';
ALTER TYPE notification_type ADD VALUE IF NOT EXISTS 'ORG_REACTIVATED';
ALTER TYPE notification_type ADD VALUE IF NOT EXISTS 'ORG_ARCHIVED';
