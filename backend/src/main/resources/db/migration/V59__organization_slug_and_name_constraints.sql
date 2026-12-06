-- P2 PR C, step 3 of 3 (contract): slug and name_normalized become NOT NULL and unique.
--   uq_organizations_slug                    every organization has its own slug (any status)
--   uq_organizations_name_normalized_live    one ACTIVE or SUSPENDED organization per normalized name
--                                            (PENDING, REJECTED and ARCHIVED ones do not take the name)
-- V58 filled both columns with the Java NameNormalizer/SlugGenerator and refused to run on a live-name conflict.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM organizations WHERE slug IS NULL OR name_normalized IS NULL) THEN
        RAISE EXCEPTION 'V59 aborted: % organizations still have no slug or name_normalized (V58 did not run on them)',
            (SELECT count(*) FROM organizations WHERE slug IS NULL OR name_normalized IS NULL);
    END IF;
END $$;

-- Safety net for an OLDER application image that runs against this schema after a rollback (it does not know the new
-- columns and inserts organizations without them). The trigger fills them so NOT NULL cannot break organization
-- creation. It uses an SQL approximation of the Java NameNormalizer (Vietnamese letters and "đ"); the application
-- always sets both values itself, so this only matters for the rolled-back image. The slug gets the first 8 characters
-- of the id so it cannot collide.
CREATE FUNCTION organization_name_fallback(name text) RETURNS text
LANGUAGE sql IMMUTABLE AS $f$
    SELECT regexp_replace(translate(lower(btrim(normalize(name, NFC))), 'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ', 'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd'), '[\s\u00a0]+', ' ', 'g')
$f$;

CREATE FUNCTION organizations_fill_name_defaults() RETURNS trigger
LANGUAGE plpgsql AS $f$
DECLARE
    base text;
BEGIN
    IF TG_OP = 'INSERT' AND NEW.name_normalized IS NULL THEN
        NEW.name_normalized := organization_name_fallback(NEW.name);
    ELSIF TG_OP = 'UPDATE' AND NEW.name IS DISTINCT FROM OLD.name
          AND NEW.name_normalized IS NOT DISTINCT FROM OLD.name_normalized THEN
        NEW.name_normalized := organization_name_fallback(NEW.name);
    END IF;
    IF TG_OP = 'INSERT' AND NEW.slug IS NULL THEN
        base := btrim(regexp_replace(NEW.name_normalized, '[^a-z0-9]+', '-', 'g'), '-');
        IF base = '' THEN base := 'org'; END IF;
        NEW.slug := left(base, 60) || '-' || substr(replace(NEW.id::text, '-', ''), 1, 8);
    END IF;
    RETURN NEW;
END
$f$;

CREATE TRIGGER trg_organizations_name_defaults
    BEFORE INSERT OR UPDATE ON organizations
    FOR EACH ROW EXECUTE FUNCTION organizations_fill_name_defaults();

ALTER TABLE organizations ALTER COLUMN slug SET NOT NULL;
ALTER TABLE organizations ALTER COLUMN name_normalized SET NOT NULL;

CREATE UNIQUE INDEX uq_organizations_slug ON organizations (slug);
CREATE UNIQUE INDEX uq_organizations_name_normalized_live ON organizations (name_normalized)
    WHERE status IN ('ACTIVE', 'SUSPENDED');
