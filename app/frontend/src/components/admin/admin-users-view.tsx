"use client";

import { Mail, MapPin, ShieldCheck, ShoppingBag, UserRound } from "lucide-react";
import { useAsyncData } from "@/hooks/use-async-data";
import { usersApi } from "@/services/users.service";
import { Badge } from "@/components/ui/badge";
import { ErrorState, LoadingState } from "@/components/ui/states";
import { formatDate } from "@/lib/utils";
import type { Role } from "@/types";

const ROLE_LABEL: Record<Role, string> = {
  ADMIN: "Admin",
  OWNER: "Owner",
  CUSTOMER: "Cliente",
};

const ROLE_STYLE: Record<Role, string> = {
  ADMIN: "bg-tueste-oscuro text-pergamino border-tueste-oscuro",
  OWNER: "bg-oliva text-pergamino border-oliva",
  CUSTOMER: "bg-pergamino-2 text-espresso border-linea",
};

export function AdminUsersView() {
  const { data: users, loading, error, refetch } = useAsyncData(
    () => usersApi.list(),
    []
  );

  if (loading) return <LoadingState label="Cargando usuarios..." />;
  if (error) return <ErrorState message={error} onRetry={refetch} />;

  return (
    <section>
      <p className="font-mono text-[11px] uppercase tracking-wider text-tueste">
        Administración
      </p>
      <h1 className="mt-1 font-display text-3xl font-medium tracking-tight text-espresso">
        Usuarios registrados
      </h1>

      <div className="glass-panel mt-7 overflow-hidden rounded-md border border-white/50">
        <div className="hidden grid-cols-[1.6fr_0.7fr_0.8fr_0.8fr] gap-4 border-b border-white/45 px-5 py-3 font-mono text-[10px] uppercase tracking-wider text-espresso/45 md:grid">
          <span>Usuario</span>
          <span>Rol</span>
          <span>Actividad</span>
          <span>Registro</span>
        </div>

        <div className="divide-y divide-white/45">
          {(users ?? []).map((user) => (
            <article
              key={user.id}
              className="grid gap-4 px-5 py-4 md:grid-cols-[1.6fr_0.7fr_0.8fr_0.8fr] md:items-center"
            >
              <div className="flex items-start gap-3">
                <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full border border-linea bg-pergamino/75">
                  <UserRound className="h-4 w-4 text-tueste" />
                </div>
                <div className="min-w-0">
                  <p className="truncate text-sm font-semibold text-espresso">
                    {user.name || "Sin nombre"}
                  </p>
                  <p className="mt-1 flex items-center gap-1.5 truncate text-xs text-espresso/55">
                    <Mail className="h-3.5 w-3.5" />
                    {user.email}
                  </p>
                </div>
              </div>

              <Badge className={ROLE_STYLE[user.role]}>
                <ShieldCheck className="h-3.5 w-3.5" />
                {ROLE_LABEL[user.role]}
              </Badge>

              <div className="flex gap-3 font-mono text-[11px] text-espresso/55">
                <span className="inline-flex items-center gap-1">
                  <ShoppingBag className="h-3.5 w-3.5" />
                  {user._count?.orders ?? 0}
                </span>
                <span className="inline-flex items-center gap-1">
                  <MapPin className="h-3.5 w-3.5" />
                  {user._count?.addresses ?? 0}
                </span>
              </div>

              <p className="font-mono text-[11px] text-espresso/45">
                {user.createdAt ? formatDate(user.createdAt) : "Sin fecha"}
              </p>
            </article>
          ))}
        </div>
      </div>
    </section>
  );
}
