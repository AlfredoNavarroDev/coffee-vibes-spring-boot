import { RouteGuard } from "@/components/auth/route-guard";
import { AdminPlatformNotesView } from "@/components/admin/admin-platform-notes-view";

export default function AdminPlatformNotesPage() {
  return (
    <RouteGuard allow={["ADMIN"]}>
      <AdminPlatformNotesView />
    </RouteGuard>
  );
}
