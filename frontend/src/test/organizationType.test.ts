import { describe, expect, it } from "vitest";
import {
  isValidEvidenceLink,
  MAX_EVIDENCE_LINKS,
  ORGANIZATION_TYPE_LABELS,
  organizationTypeLabel,
  USER_SELECTABLE_TYPES,
} from "../lib/organizationType";

describe("organization types", () => {
  it("uses the agreed Vietnamese labels", () => {
    expect(ORGANIZATION_TYPE_LABELS).toEqual({
      CLUB: "Câu lạc bộ",
      UNIVERSITY_UNION: "Đoàn/Hội trường",
      FACULTY_UNION: "Đoàn/Hội khoa",
      VOLUNTEER_TEAM: "Đội/Nhóm tình nguyện",
      STUDENT_GROUP: "Lớp/Nhóm sinh viên",
      DEPARTMENT: "Phòng/Ban/Khoa",
      OFFICIAL_STORE: "Cửa hàng chính thức",
      OTHER: "Khác",
    });
  });

  it("never offers OFFICIAL_STORE to a user and falls back to Khác", () => {
    expect(USER_SELECTABLE_TYPES).not.toContain("OFFICIAL_STORE");
    expect(USER_SELECTABLE_TYPES).toHaveLength(7);
    expect(organizationTypeLabel(undefined)).toBe("Khác");
    expect(organizationTypeLabel("SOMETHING_NEW")).toBe("Khác");
    expect(organizationTypeLabel("CLUB")).toBe("Câu lạc bộ");
  });

  it("accepts only https links of at most 500 characters", () => {
    expect(MAX_EVIDENCE_LINKS).toBe(5);
    expect(isValidEvidenceLink("https://facebook.com/club")).toBe(true);
    expect(isValidEvidenceLink("http://facebook.com/club")).toBe(false);
    expect(isValidEvidenceLink("javascript:alert(1)")).toBe(false);
    expect(isValidEvidenceLink("not a url")).toBe(false);
    expect(isValidEvidenceLink("https://example.com/" + "a".repeat(481))).toBe(false);
  });
});
