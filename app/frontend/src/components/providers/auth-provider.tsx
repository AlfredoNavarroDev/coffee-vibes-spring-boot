"use client";

import { useEffect } from "react";
import { useAuthStore } from "@/store/auth.store";
import { authApi } from "@/services/auth.service";
import { isSessionInvalid } from "@/lib/session";

/** Comprueba la sesión guardada en segundo plano: no bloquea la página mientras el servidor responde. */
export function AuthProvider({ children }: { children: React.ReactNode }) {
  const token = useAuthStore((s) => s.token);
  const setUser = useAuthStore((s) => s.setUser);
  const logout = useAuthStore((s) => s.logout);

  useEffect(() => {
    if (!token) return;

    let cancelled = false;
    authApi.me().then(
      (user) => {
        if (!cancelled) setUser(user);
      },
      (error) => {
        if (!cancelled && isSessionInvalid(error)) logout();
      }
    );

    return () => {
      cancelled = true;
    };
  }, [token, setUser, logout]);

  return <>{children}</>;
}
