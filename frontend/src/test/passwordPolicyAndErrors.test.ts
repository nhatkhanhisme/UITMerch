import { AxiosError, type AxiosResponse } from "axios";
import { describe, expect, it } from "vitest";
import { getApiErrorMessage } from "../api/auth";
import {
  PASSWORD_MAX_LENGTH,
  PASSWORD_POLICY_MESSAGE,
  isStrongPassword,
  passwordPolicyError,
} from "../lib/passwordPolicy";

function apiError(status: number, body: unknown) {
  const response = { status, data: body, statusText: "", headers: {}, config: {} } as AxiosResponse;
  return new AxiosError("Request failed", "ERR_BAD_REQUEST", undefined, undefined, response);
}

describe("password policy (mirrors backend @StrongPassword)", () => {
  it.each(["Password1", "aB3defgh", `Xx1${"y".repeat(PASSWORD_MAX_LENGTH - 3)}`, "Mậtkhẩu1A"])("accepts %s", (value) => {
    expect(isStrongPassword(value)).toBe(true);
    expect(passwordPolicyError(value)).toBeNull();
  });

  it.each(["Pass1", "password1", "PASSWORD1", "Password", "12345678", "", `Xx1${"y".repeat(PASSWORD_MAX_LENGTH - 2)}`])(
    "rejects %s with the shared message",
    (value) => {
      expect(isStrongPassword(value)).toBe(false);
      expect(passwordPolicyError(value)).toBe(PASSWORD_POLICY_MESSAGE);
    },
  );
});

describe("getApiErrorMessage with validation errors", () => {
  it("shows the translated message of the first failing field", () => {
    const error = apiError(400, {
      success: false,
      message: "Validation failed",
      data: { password: "Password must be 8-128 characters and include uppercase, lowercase, and a number" },
    });
    expect(getApiErrorMessage(error)).toBe(PASSWORD_POLICY_MESSAGE);
  });

  it("does not let the generic password entry swallow the policy message", () => {
    const error = apiError(400, { message: "Password must be 8-128 characters and include uppercase, lowercase, and a number" });
    expect(getApiErrorMessage(error)).toBe(PASSWORD_POLICY_MESSAGE);
  });

  it("translates a bare 'Validation failed' instead of showing English", () => {
    expect(getApiErrorMessage(apiError(400, { message: "Validation failed" }))).toBe("Dữ liệu chưa hợp lệ. Vui lòng kiểm tra lại các trường.");
  });

  it("still maps wrong-credential style messages and ignores non-field data on other statuses", () => {
    expect(getApiErrorMessage(apiError(401, { message: "Invalid email or password", data: { password: "x" } })))
      .toBe("Mật khẩu không đúng. Vui lòng kiểm tra lại.");
    expect(getApiErrorMessage(apiError(400, { message: "Something odd", data: ["a"] }))).toBe("Something odd");
  });
});
