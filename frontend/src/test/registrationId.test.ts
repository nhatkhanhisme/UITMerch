import { AxiosError, type InternalAxiosRequestConfig } from "axios";
import { beforeEach, describe, expect, it } from "vitest";
import { REGISTRATION_NOTICE, unverifiedRegistrationId } from "../api/auth";
import { forgetRegistrationId, recallRegistrationId, rememberRegistrationId } from "../lib/registrationId";

function forbidden(message: string, data: unknown) {
  const config = { headers: {} } as InternalAxiosRequestConfig;
  return new AxiosError("x", "ERR_BAD_REQUEST", config, undefined, {
    config, status: 403, statusText: "403", headers: {}, data: { message, data },
  });
}

describe("registrationId", () => {
  beforeEach(() => sessionStorage.clear());

  it("is remembered per email, ignoring case, and can be forgotten", () => {
    rememberRegistrationId("A@UIT.edu.vn", "id-1");
    expect(recallRegistrationId("a@uit.edu.vn")).toBe("id-1");
    expect(recallRegistrationId("other@uit.edu.vn")).toBeUndefined();
    forgetRegistrationId("a@uit.edu.vn");
    expect(recallRegistrationId("a@uit.edu.vn")).toBeUndefined();
  });

  it("ignores a missing id", () => {
    rememberRegistrationId("a@uit.edu.vn", undefined);
    expect(recallRegistrationId("a@uit.edu.vn")).toBeUndefined();
  });

  it("is read from the 403 of an unverified login and from nothing else", () => {
    expect(unverifiedRegistrationId(forbidden("Email is not verified yet.", { registrationId: "id-2" }))).toBe("id-2");
    expect(unverifiedRegistrationId(forbidden("Email is not verified yet.", null))).toBeUndefined();
    expect(unverifiedRegistrationId(forbidden("Forbidden", { registrationId: "id-3" }))).toBeUndefined();
    expect(unverifiedRegistrationId(new Error("boom"))).toBeUndefined();
  });

  it("shows the agreed copy after every registration", () => {
    expect(REGISTRATION_NOTICE).toBe("Nếu email hợp lệ, mã xác minh đã được gửi. Nếu bạn đã có tài khoản, hãy đăng nhập hoặc dùng Quên mật khẩu.");
  });
});
