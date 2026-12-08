import { apiClient } from "./client";
import type { ApiResponse, OrderResponse, OrganizationResponse, UserSummaryResponse } from "../types/shared";

export type ListUsersParams = {
  role?: string;
  sort?: string;
  page?: number;
  size?: number;
};

export type ListOrgsParams = {
  status?: string;
  sort?: string;
  page?: number;
  size?: number;
};

export type ListOrdersParams = {
  status?: string;
  sort?: string;
  page?: number;
  size?: number;
};

type WireUserSummary = Omit<UserSummaryResponse, "isActive" | "isVerified"> & {
  isActive?: boolean; isVerified?: boolean; active?: boolean; verified?: boolean;
};
export function normalizeUserSummary(user: WireUserSummary): UserSummaryResponse {
  return { ...user, isActive: user.isActive ?? user.active ?? false, isVerified: user.isVerified ?? user.verified ?? false };
}

export async function adminListUsers(params?: ListUsersParams) {
  const { data } = await apiClient.get<ApiResponse<WireUserSummary[]>>(
    "/api/v1/admin/users",
    { params },
  );
  return { ...data, data: data.data.map(normalizeUserSummary) };
}

export async function adminUpdateUserRole(userId: string, role: string) {
  const { data } = await apiClient.patch<ApiResponse<WireUserSummary>>(
    `/api/v1/admin/users/${userId}/role`,
    { role },
  );
  return { ...data, data: normalizeUserSummary(data.data) };
}

export async function adminSetUserActive(userId: string, active: boolean) {
  const { data } = await apiClient.patch<ApiResponse<WireUserSummary>>(
    `/api/v1/admin/users/${userId}/active`,
    null,
    { params: { active } },
  );
  return { ...data, data: normalizeUserSummary(data.data) };
}

export async function adminListOrganizations(params?: ListOrgsParams) {
  const { data } = await apiClient.get<ApiResponse<OrganizationResponse[]>>(
    "/api/v1/admin/organizations",
    { params },
  );
  return data;
}

export async function adminUpdateOrgStatus(orgId: string, status: string) {
  const { data } = await apiClient.patch<ApiResponse<OrganizationResponse>>(
    `/api/v1/admin/organizations/${orgId}/status`,
    { status },
  );
  return data;
}

export async function adminChangeOrgType(orgId: string, type: string) {
  const { data } = await apiClient.patch<ApiResponse<OrganizationResponse>>(
    `/api/v1/admin/organizations/${orgId}/type`,
    { type },
  );
  return data;
}

export async function adminListOrders(params?: ListOrdersParams) {
  const { data } = await apiClient.get<ApiResponse<OrderResponse[]>>(
    "/api/v1/admin/orders",
    { params },
  );
  return data;
}
