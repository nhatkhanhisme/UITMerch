-- P3 PR C: what kind of organization it is, how to reach it, and the links an admin reviews before approving.
-- All additive: the previous image ignores the three columns. varchar(30), not a native enum, because the list of types will change.
-- type            one of OrganizationType; existing organizations become OTHER
-- contact_email   where the organization can be reached (the owner's account email by default); manage views only
-- evidence_urls   at most 5 https links (application rule), manage views only
ALTER TABLE organizations
    ADD COLUMN type          varchar(30) NOT NULL DEFAULT 'OTHER',
    ADD COLUMN contact_email varchar(255),
    ADD COLUMN evidence_urls jsonb;
