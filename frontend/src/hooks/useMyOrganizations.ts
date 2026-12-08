import { useQuery } from "@tanstack/react-query";
import { getOwnOrganizations } from "../api/organization";
import { useAuthStore } from "../stores/authStore";

/**
 * The organizations the signed-in user belongs to (`/organizations/mine`). The organizer screens follow this list,
 * not the stored role: a CUSTOMER who created an organization manages it like any organizer.
 */
export function useMyOrganizations() {
  const user = useAuthStore((state) => state.user);
  const enabled = Boolean(user) && user?.role !== "ADMIN";
  const query = useQuery({
    queryKey: ["my-organizations", user?.id],
    queryFn: () => getOwnOrganizations({ size: 100 }),
    enabled,
    staleTime: 60_000,
  });
  const organizations = query.data?.data ?? [];
  return { ...query, organizations, hasOrganization: organizations.length > 0 };
}
