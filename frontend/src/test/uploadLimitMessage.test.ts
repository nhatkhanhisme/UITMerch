import { AxiosError, type InternalAxiosRequestConfig } from "axios";
import { describe, expect, it } from "vitest";
import { getApiErrorMessage } from "../api/auth";

function conflict(message: string) {
  const config = { headers: {} } as InternalAxiosRequestConfig;
  return new AxiosError("x", "ERR_BAD_REQUEST", config, undefined, {
    config, status: 409, statusText: "409", headers: {}, data: { success: false, message },
  });
}

describe("upload limit messages", () => {
  it("explains the limit of an organization that is not active yet", () => {
    const text = getApiErrorMessage(conflict("An organization that is not active yet has reached its upload limit (number of images or total size)."));
    expect(text).toContain("tối đa 10 ảnh");
    expect(text).toContain("20 MB");
  });

  it("explains that an archived organization cannot upload", () => {
    expect(getApiErrorMessage(conflict("An archived organization cannot upload images."))).toBe("Tổ chức đã lưu trữ không thể tải ảnh lên.");
  });
});
