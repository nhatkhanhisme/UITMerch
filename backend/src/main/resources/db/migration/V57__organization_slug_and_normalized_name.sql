-- P2 PR C, step 1 of 3 (expand): the columns only, nullable. V58 backfills them from the Java NameNormalizer and
-- SlugGenerator (the single source of truth for both), V59 makes them NOT NULL and unique.
ALTER TABLE organizations ADD COLUMN slug varchar(100);
ALTER TABLE organizations ADD COLUMN name_normalized varchar(255);
CREATE INDEX idx_organizations_name_normalized ON organizations (name_normalized);
