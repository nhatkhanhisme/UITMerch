-- P3 PR B: ties an email-verification OTP to the registration that created it.
-- NULL for accounts that never registered through the new flow and for verified accounts (cleared on verify).
-- Additive and nullable: the previous image ignores the column.
ALTER TABLE users ADD COLUMN registration_id uuid;
