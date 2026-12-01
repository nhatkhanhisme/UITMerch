-- P0: one mailbox is one account. Canonical form = lower(btrim(email)), see EmailNormalizer.
-- Runbook: run the duplicate query below BEFORE deploying; this migration refuses to guess which account wins.
--   SELECT lower(btrim(email)) AS email, count(*) FROM users GROUP BY 1 HAVING count(*) > 1;
DO $$
DECLARE
    duplicates text;
BEGIN
    SELECT string_agg(canonical || ' (' || copies || ' accounts)', ', ' ORDER BY canonical)
      INTO duplicates
      FROM (SELECT lower(btrim(email)) AS canonical, count(*) AS copies
              FROM users GROUP BY lower(btrim(email)) HAVING count(*) > 1) d;
    IF duplicates IS NOT NULL THEN
        RAISE EXCEPTION 'V51 aborted: emails that collide after normalization must be merged or renamed by hand first: %', duplicates;
    END IF;
END $$;

UPDATE users SET email = lower(btrim(email)) WHERE email <> lower(btrim(email));

-- Also protects against an older instance still inserting mixed-case emails during an overlapping deploy.
CREATE UNIQUE INDEX uq_users_email_lower ON users (lower(email));
