import { RouteGuard } from "@/components/auth/route-guard";
import { AdminUsersView } from "@/components/admin/admin-users-view";

export default function AdminUsersPage() {
  return (
    <RouteGuard allow={["ADMIN"]}>
      <AdminUsersView />
    </RouteGuard>
  );
}
