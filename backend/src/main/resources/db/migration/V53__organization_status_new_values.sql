-- P1a: the new organization lifecycle values. ADD VALUE lives in its own file: PostgreSQL cannot use a
-- newly added enum value in the same transaction, so no data is migrated here (see V55 in P1b).
-- INACTIVE stays: it is retired by V55 and only removed from the Java enum in the final contract phase.
ALTER TYPE organization_status ADD VALUE IF NOT EXISTS 'REJECTED';
ALTER TYPE organization_status ADD VALUE IF NOT EXISTS 'SUSPENDED';
ALTER TYPE organization_status ADD VALUE IF NOT EXISTS 'ARCHIVED';
