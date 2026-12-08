import axios from "axios";
import { apiClient, authPost } from "./client";
import { withRefreshLock } from "../lib/refreshLock";
import type { AuthSession, UserRole } from "../types/auth";
import { PASSWORD_POLICY_MESSAGE } from "../lib/passwordPolicy";

export type ApiResponse<T> = {
  success: boolean;
  message: string;
  data: T;
  meta?: unknown;
};

export type AuthResponse = {
  token: string;
  tokenType: string;
  userId: string;
  email: string;
  fullName: string;
  role: UserRole;
  isVerified: boolean;
};

export type LoginRequest = {
  email: string;
  password: string;
};

export type RegisterRequest = {
  email: string;
  password: string;
  fullName: string;
  phone?: string;
  address?: string;
};

export type VerifyEmailRequest = {
  email: string;
  otpCode: string;
  /** From the registration answer or the 403 of login; without it the server treats the call as a legacy client. */
  registrationId?: string;
};

export type RegistrationResult = { registrationId: string };

// Shown after every registration: the server answers the same way whether or not the email can be used.
export const REGISTRATION_NOTICE =
  "Nếu email hợp lệ, mã xác minh đã được gửi. Nếu bạn đã có tài khoản, hãy đăng nhập hoặc dùng Quên mật khẩu.";

export async function login(request: LoginRequest) {
  const { data } = await withRefreshLock(() => authPost<ApiResponse<AuthResponse>>("/api/v1/auth/login", request));

  return data;
}

export async function registerCustomer(request: RegisterRequest) {
  const { data } = await apiClient.post<ApiResponse<RegistrationResult>>(
    "/api/v1/auth/register",
    request,
  );

  return data;
}

export async function registerOrganizer(request: RegisterRequest) {
  const { data } = await apiClient.post<ApiResponse<RegistrationResult>>(
    "/api/v1/auth/register/organizer",
    request,
  );

  return data;
}

export async function verifyEmail(request: VerifyEmailRequest) {
  const { data } = await apiClient.post<ApiResponse<null>>(
    "/api/v1/auth/verify-email",
    request,
  );

  return data;
}

export function toAuthSession(payload: AuthResponse): AuthSession {
  return {
    accessToken: payload.token,
    tokenType: payload.tokenType,
    user: {
      id: payload.userId,
      email: payload.email,
      fullName: payload.fullName,
      role: payload.role,
      isVerified: payload.isVerified,
    },
  };
}

export async function resendOtp(email: string, registrationId?: string) {
  const { data } = await apiClient.post<ApiResponse<null>>(
    "/api/v1/auth/resend-otp",
    registrationId ? { email, registrationId } : { email },
  );
  return data;
}

export async function forgotPassword(email: string) {
  const { data } = await apiClient.post<ApiResponse<null>>(
    "/api/v1/auth/forgot-password",
    { email },
  );
  return data;
}

export async function resetPassword(request: {
  email: string;
  otpCode: string;
  newPassword: string;
}) {
  const { data } = await apiClient.post<ApiResponse<null>>(
    "/api/v1/auth/reset-password",
    request,
  );
  return data;
}

export async function logout(_token?: string) {
  const { data } = await withRefreshLock(() => authPost<ApiResponse<null>>("/api/v1/auth/logout"));
  try { localStorage.setItem("uitmerch-auth-invalidated", crypto.randomUUID()); } catch { /* Optional cross-tab notice. */ }
  return data;
}

// Maps known technical/English backend messages to user-friendly Vietnamese text.
// Checked as case-insensitive substrings so partial matches still translate.
const BACKEND_MESSAGE_MAP: Array<[string, string]> = [
  ["already in your cart", "Sản phẩm đã có trong giỏ hàng. Bạn có thể thay đổi số lượng ngay trong giỏ."],
  ["insufficient stock", "Số lượng tồn kho không đủ. Vui lòng chọn số lượng ít hơn."],
  ["out of stock", "Sản phẩm đã hết hàng."],
  // Cart/wishlist/detail 404s for hidden merch: say what happened instead of the generic "not found".
  ["merch item not found", "Sản phẩm không còn được bán."],
  ["has reached its upload limit", "Tổ chức chưa được duyệt chỉ được tải lên tối đa 10 ảnh (tổng 20 MB). Hãy chờ được duyệt để tải thêm."],
  ["archived organization cannot upload", "Tổ chức đã lưu trữ không thể tải ảnh lên."],
  ["not found", "Không tìm thấy thông tin yêu cầu. Vui lòng thử lại."],
  ["unauthorized", "Bạn cần đăng nhập để thực hiện thao tác này."],
  ["forbidden", "Bạn không có quyền thực hiện thao tác này."],
  ["already exists", "Dữ liệu này đã tồn tại trong hệ thống."],
  ["invalid otp", "Mã OTP không đúng hoặc đã hết hạn. Vui lòng thử lại."],
  ["otp expired", "Mã OTP đã hết hạn. Vui lòng yêu cầu mã mới."],
  ["not verified", "Email chưa được xác thực. Vui lòng kiểm tra hộp thư để lấy mã OTP."],
  // These two must stay above the generic "password" entry, which would otherwise swallow them.
  ["8-128 characters", PASSWORD_POLICY_MESSAGE],
  ["validation failed", "Dữ liệu chưa hợp lệ. Vui lòng kiểm tra lại các trường."],
  ["password", "Mật khẩu không đúng. Vui lòng kiểm tra lại."],
  ["network error", "Không thể kết nối đến máy chủ. Vui lòng kiểm tra mạng và thử lại."],
];

function translateBackendMessage(raw: string): string {
  const lower = raw.toLowerCase();
  for (const [pattern, friendly] of BACKEND_MESSAGE_MAP) {
    if (lower.includes(pattern)) return friendly;
  }
  // Return the original if no translation matches — it may already be in Vietnamese.
  return raw;
}

export function isUnverifiedEmailError(error: unknown): boolean {
  if (axios.isAxiosError(error)) {
    if (error.response?.status === 403) {
      const message: unknown = error.response.data?.message;
      if (typeof message === "string" && message.toLowerCase().includes("not verified")) {
        return true;
      }
    }
  }
  return false;
}

/** The id the server returns with the 403 of a login whose password was right but whose email is not verified. */
export function unverifiedRegistrationId(error: unknown): string | undefined {
  if (!isUnverifiedEmailError(error) || !axios.isAxiosError(error)) return undefined;
  const id: unknown = error.response?.data?.data?.registrationId;
  return typeof id === "string" ? id : undefined;
}

export function getApiErrorMessage(
  error: unknown,
  fallbackMessage = "Đã xảy ra lỗi. Vui lòng thử lại.",
) {
  if (axios.isAxiosError(error)) {
    // A 400 "Validation failed" carries the real reason per field in `data` ({ field: message }): show the first one.
    const fieldErrors: unknown = error.response?.data?.data;
    if (error.response?.status === 400 && fieldErrors && typeof fieldErrors === "object" && !Array.isArray(fieldErrors)) {
      const first = Object.values(fieldErrors).find((value): value is string => typeof value === "string" && value.trim().length > 0);
      if (first) return translateBackendMessage(first.trim());
    }
    const message = error.response?.data?.message;
    if (typeof message === "string" && message.trim().length > 0) {
      return translateBackendMessage(message.trim());
    }
  }

  if (error instanceof Error && error.message.trim().length > 0) {
    return translateBackendMessage(error.message.trim());
  }

  return fallbackMessage;
}
