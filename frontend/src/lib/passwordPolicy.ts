/**
 * Account password policy. Mirrors the backend `@StrongPassword` constraint: 8-128 characters with at least one
 * uppercase letter, one lowercase letter and one digit. Keep both in sync.
 */
export const PASSWORD_MIN_LENGTH = 8;
export const PASSWORD_MAX_LENGTH = 128;

/** Shown for local checks and used as the translation of the backend's "…8-128 characters…" message. */
export const PASSWORD_POLICY_MESSAGE =
  "Mật khẩu phải có 8–128 ký tự, gồm chữ hoa, chữ thường và chữ số.";

export function isStrongPassword(password: string): boolean {
  return (
    password.length >= PASSWORD_MIN_LENGTH &&
    password.length <= PASSWORD_MAX_LENGTH &&
    /\p{Lu}/u.test(password) &&
    /\p{Ll}/u.test(password) &&
    /\p{Nd}/u.test(password)
  );
}

/** Returns the policy message when the password is not acceptable, otherwise null. */
export function passwordPolicyError(password: string): string | null {
  return isStrongPassword(password) ? null : PASSWORD_POLICY_MESSAGE;
}
