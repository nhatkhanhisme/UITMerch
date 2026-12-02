import type { OrganizationStatus } from "../types/profile";

/**
 * Vietnamese labels for every organization status the backend can return. INACTIVE is the legacy value that the
 * backend retires in a later phase; the other three are the new lifecycle values.
 */
export const ORGANIZATION_STATUS_LABELS: Record<OrganizationStatus, string> = {
  PENDING: "Chờ duyệt",
  ACTIVE: "Hoạt động",
  INACTIVE: "Tạm ngừng",
  REJECTED: "Bị từ chối",
  SUSPENDED: "Bị đình chỉ",
  ARCHIVED: "Đã lưu trữ",
};

/** Label for any status string; unknown values from a newer backend fall back to the raw value. */
export function organizationStatusLabel(status: string | null | undefined): string {
  if (!status) return "Chưa cập nhật";
  return (ORGANIZATION_STATUS_LABELS as Record<string, string>)[status] ?? status;
}

export type AdminOrganizationAction = "approve" | "reject" | "suspend" | "reactivate";

/**
 * Which admin actions make sense for a status. They are exactly the transitions the backend accepts, so a button
 * is never offered for a move that would be refused (for example "suspend" on an organization that is not ACTIVE).
 * - PENDING:             approve, reject
 * - ACTIVE:              suspend
 * - INACTIVE, SUSPENDED: reactivate
 * - REJECTED, ARCHIVED, unknown: nothing
 */
export function adminOrganizationActions(status: string): AdminOrganizationAction[] {
  switch (status) {
    case "PENDING":
      return ["approve", "reject"];
    case "ACTIVE":
      return ["suspend"];
    case "INACTIVE":
    case "SUSPENDED":
      return ["reactivate"];
    default:
      return [];
  }
}
