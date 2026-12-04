import type { UserRole } from "./auth";

export type CustomerProfile = {
  id: string;
  email: string;
  fullName: string;
  phone?: string | null;
  address?: string | null;
  avatarUrl?: string | null;
  role: UserRole;
  createdAt: string;
};

export type CustomerProfileUpdate = {
  fullName?: string;
  phone?: string;
  address?: string;
  avatarUrl?: string | null;
};

export type OrganizationStatus =
  | "PENDING"
  | "ACTIVE"
  | "INACTIVE" // legacy; retired by the backend in a later phase
  | "REJECTED"
  | "SUSPENDED"
  | "ARCHIVED";

export type OrganizerProfile = {
  id: string;
  ownerId: string;
  name: string;
  description?: string | null;
  logoUrl?: string | null;
  coverUrl?: string | null;
  status: OrganizationStatus;
  /** Why the organization is in this status; only returned to its owner and admins. */
  statusReason?: string | null;
  statusChangedAt?: string | null;
  createdAt: string;
  updatedAt: string;
};

export type OrganizerProfileUpdate = {
  name?: string;
  description?: string;
  logoUrl?: string | null;
  coverUrl?: string | null;
};
