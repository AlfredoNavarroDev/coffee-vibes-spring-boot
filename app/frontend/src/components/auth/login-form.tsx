"use client";

import { useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { z } from "zod";
import { toast } from "sonner";
import { useGoogleLogin, type TokenResponse } from "@react-oauth/google";
import { authApi } from "@/services/auth.service";
import { useAuthStore, isStaff } from "@/store/auth.store";
import { getApiErrorMessage } from "@/lib/api-client";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";

const schema = z.object({
  email: z.string().email("Ingresa un email válido"),
  password: z.string().min(1, "La contraseña es requerida"),
});

type FormValues = z.infer<typeof schema>;

export function LoginForm() {
  const router = useRouter();
  const params = useSearchParams();
  const next = params.get("next");
  const setAuth = useAuthStore((s) => s.setAuth);
  const [submitting, setSubmitting] = useState(false);
  const [googleSubmitting, setGoogleSubmitting] = useState(false);

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<FormValues>({ resolver: zodResolver(schema) });

  const googleLogin = useGoogleLogin({
    onSuccess: async (tokenResponse: TokenResponse) => {
      setGoogleSubmitting(true);
      try {
        const res = await fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
          headers: { Authorization: `Bearer ${tokenResponse.access_token}` },
        });
        const profile: { email: string; name: string; sub: string } = await res.json();

        const result = await authApi.googleAuth({
          email: profile.email,
          name: profile.name,
          googleId: profile.sub,
        });
        setAuth(result.user, result.token);
        toast.success(`Bienvenido, ${result.user.name || result.user.email}`);
        router.push(next || (isStaff(result.user.role) ? "/admin" : "/tienda"));
      } catch (err) {
        toast.error(getApiErrorMessage(err));
      } finally {
        setGoogleSubmitting(false);
      }
    },
    onError: () => {
      toast.error("Error al iniciar sesión con Google");
    },
  });

  async function onSubmit(values: FormValues) {
    setSubmitting(true);
    try {
      const result = await authApi.login(values);
      setAuth(result.user, result.token);
      toast.success(`Bienvenido, ${result.user.name || result.user.email}`);
      router.push(next || (isStaff(result.user.role) ? "/admin" : "/tienda"));
    } catch (err) {
      toast.error(getApiErrorMessage(err));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div>
      <p className="font-mono text-[11px] uppercase tracking-wider text-tueste">
        Bienvenido de vuelta
      </p>
      <h1 className="mt-1 font-display text-3xl font-medium tracking-tight text-espresso">
        Ingresa a tu cuenta
      </h1>

      <form onSubmit={handleSubmit(onSubmit)} className="mt-7 flex flex-col gap-4">
        <Input
          label="Email"
          type="email"
          placeholder="tu@email.com"
          error={errors.email?.message}
          {...register("email")}
        />
        <Input
          label="Contraseña"
          type="password"
          placeholder="••••••••"
          error={errors.password?.message}
          {...register("password")}
        />
        <Button type="submit" size="lg" fullWidth loading={submitting} className="mt-2">
          Ingresar
        </Button>
      </form>

      <div className="relative my-6">
        <div className="absolute inset-0 flex items-center">
          <div className="w-full border-t border-linea" />
        </div>
        <div className="relative flex justify-center text-xs uppercase">
          <span className="bg-crudo px-2 text-espresso/50">O continúa con</span>
        </div>
      </div>

      <button
        type="button"
        onClick={() => googleLogin()}
        disabled={googleSubmitting}
        className="flex w-full items-center justify-center gap-3 rounded-sm border border-linea-fuerte bg-white px-4 py-2.5 text-sm font-medium text-espresso transition-colors hover:bg-pergamino-2 disabled:opacity-50"
      >
        {googleSubmitting ? (
          <div className="h-5 w-5 animate-spin rounded-full border-2 border-linea-fuerte border-t-tueste" />
        ) : (
          <svg className="h-5 w-5" viewBox="0 0 24 24">
            <path
              d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92a5.06 5.06 0 0 1-2.2 3.32v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.1z"
              fill="#4285F4"
            />
            <path
              d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z"
              fill="#34A853"
            />
            <path
              d="M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.07H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.93l2.85-2.22.81-.62z"
              fill="#FBBC05"
            />
            <path
              d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.07l3.66 2.84c.87-2.6 3.3-4.53 6.16-4.53z"
              fill="#EA4335"
            />
          </svg>
        )}
        {googleSubmitting ? "Conectando..." : "Ingresa con Google"}
      </button>

      <p className="mt-6 text-center text-sm text-espresso/60">
        ¿No tienes cuenta?{" "}
        <Link href="/registro" className="font-medium text-tueste-oscuro hover:underline">
          Regístrate
        </Link>
      </p>

      <div className="mt-8 rounded-sm border border-linea-fuerte bg-pergamino-2 p-3.5">
        <p className="font-mono text-[10px] uppercase tracking-wider text-espresso/45">
          Cuentas de prueba (seed)
        </p>
        <ul className="mt-1.5 space-y-0.5 text-xs text-espresso/55">
          <li>cliente@test.com / test123</li>
          <li>owner@coffeevibes.com / owner123</li>
          <li>admin@coffeevibes.com / admin123</li>
        </ul>
      </div>
    </div>
  );
}