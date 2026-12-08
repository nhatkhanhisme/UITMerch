import type { OrganizationType } from "../types/shared";

export const ORGANIZATION_TYPE_LABELS: Record<OrganizationType, string> = {
  CLUB: "Câu lạc bộ",
  UNIVERSITY_UNION: "Đoàn/Hội trường",
  FACULTY_UNION: "Đoàn/Hội khoa",
  VOLUNTEER_TEAM: "Đội/Nhóm tình nguyện",
  STUDENT_GROUP: "Lớp/Nhóm sinh viên",
  DEPARTMENT: "Phòng/Ban/Khoa",
  OFFICIAL_STORE: "Cửa hàng chính thức",
  OTHER: "Khác",
};

/** OFFICIAL_STORE is handed out by an administrator only. */
export const USER_SELECTABLE_TYPES = (Object.keys(ORGANIZATION_TYPE_LABELS) as OrganizationType[]).filter(
  (type) => type !== "OFFICIAL_STORE",
);

export function organizationTypeLabel(type?: string | null): string {
  return (type && ORGANIZATION_TYPE_LABELS[type as OrganizationType]) || ORGANIZATION_TYPE_LABELS.OTHER;
}

export const MAX_EVIDENCE_LINKS = 5;

/** The backend accepts https links only, at most 500 characters. */
export function isValidEvidenceLink(value: string): boolean {
  if (value.length > 500) return false;
  try {
    return new URL(value).protocol === "https:";
  } catch {
    return false;
  }
}
