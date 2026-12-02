import { describe, expect, it } from "vitest";
import {
  ORGANIZATION_STATUS_LABELS,
  adminOrganizationActions,
  organizationStatusLabel,
} from "../lib/organizationStatus";

describe("organization status labels", () => {
  it("has a Vietnamese label for every status the backend can return", () => {
    for (const status of ["PENDING", "ACTIVE", "INACTIVE", "REJECTED", "SUSPENDED", "ARCHIVED"] as const) {
      expect(ORGANIZATION_STATUS_LABELS[status]).toBeTruthy();
      expect(organizationStatusLabel(status)).toBe(ORGANIZATION_STATUS_LABELS[status]);
    }
  });

  it("falls back to the raw value for statuses a newer backend adds, and to a placeholder for none", () => {
    expect(organizationStatusLabel("SOMETHING_NEW")).toBe("SOMETHING_NEW");
    expect(organizationStatusLabel(undefined)).toBe("Chưa cập nhật");
    expect(organizationStatusLabel("")).toBe("Chưa cập nhật");
  });
});

describe("admin organization actions", () => {
  it.each([
    ["PENDING", ["approve", "reject"]],
    ["ACTIVE", ["suspend"]],
    ["INACTIVE", ["reactivate"]],
    ["SUSPENDED", ["reactivate"]],
    ["REJECTED", []],
    ["ARCHIVED", []],
    ["SOMETHING_NEW", []],
  ])("%s offers %j", (status, expected) => {
    expect(adminOrganizationActions(status)).toEqual(expected);
  });

  it("never offers suspend unless the organization is ACTIVE", () => {
    for (const status of ["PENDING", "INACTIVE", "REJECTED", "SUSPENDED", "ARCHIVED"]) {
      expect(adminOrganizationActions(status)).not.toContain("suspend");
    }
  });
});
