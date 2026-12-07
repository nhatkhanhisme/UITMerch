// The registrationId ties an email-verification code to the registration that created it (P3 B).
// Kept per email in sessionStorage so a reload of the verification form does not lose it.
const KEY = "uitmerch-registration-ids";

function read(): Record<string, string> {
  try {
    const raw = sessionStorage.getItem(KEY);
    const parsed: unknown = raw ? JSON.parse(raw) : {};
    return parsed && typeof parsed === "object" ? (parsed as Record<string, string>) : {};
  } catch {
    return {};
  }
}

const keyOf = (email: string) => email.trim().toLowerCase();

export function rememberRegistrationId(email: string, registrationId: string | undefined | null) {
  if (!registrationId) return;
  try {
    sessionStorage.setItem(KEY, JSON.stringify({ ...read(), [keyOf(email)]: registrationId }));
  } catch {
    /* Storage can be unavailable (private mode); the id then lives in component state only. */
  }
}

export function recallRegistrationId(email: string): string | undefined {
  const value = read()[keyOf(email)];
  return typeof value === "string" ? value : undefined;
}

export function forgetRegistrationId(email: string) {
  const next = read();
  delete next[keyOf(email)];
  try {
    sessionStorage.setItem(KEY, JSON.stringify(next));
  } catch {
    /* Nothing to clean. */
  }
}
