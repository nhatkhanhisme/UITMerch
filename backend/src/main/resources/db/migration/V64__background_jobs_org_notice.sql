-- P3 PR F1: the outbox learns the ORG_NOTICE kind, an idempotency key and a reason for failure.
--   dedupe_key  at most one job per key (ORG_NOTICE:<historyId>, ORG_NOTICE:<historyId>:<userId>); NULL for jobs without one
--   last_error  class name of the last exception only (never its message: it may carry an address or a credential)
-- Additive. A previous image fails an ORG_NOTICE job five times ("Unknown job kind") and marks it DEAD; nothing else changes.
ALTER TABLE background_jobs DROP CONSTRAINT background_jobs_kind_check;
ALTER TABLE background_jobs ADD CONSTRAINT background_jobs_kind_check CHECK (kind IN ('EMAIL', 'EMBEDDING', 'ANNOUNCEMENT', 'ORG_NOTICE'));
ALTER TABLE background_jobs ADD COLUMN dedupe_key varchar(200);
ALTER TABLE background_jobs ADD COLUMN last_error varchar(200);
CREATE UNIQUE INDEX uq_background_jobs_dedupe ON background_jobs (dedupe_key) WHERE dedupe_key IS NOT NULL;
