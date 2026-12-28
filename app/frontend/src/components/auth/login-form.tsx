"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { z } from "zod";
import { toast } from "sonner";
import { authApi } from "@/services/auth.service";
import { useAuthStore, isStaff } from "@/store/auth.store";
import { getApiErrorMessage } from "@/lib/api-client";
import { useCooldown } from "@/hooks/use-cooldown";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import { Coffee, Sparkles } from "lucide-react";

declare global {
  interface Window {
    google?: {
      accounts: {
        id: {
          initialize: (config: {
            client_id: string;
            callback: (response: { credential?: string }) => void;
          }) => void;
          renderButton: (
            parent: HTMLElement,
            options: {
              theme?: "outline" | "filled_blue" | "filled_black";
              size?: "large" | "medium" | "small";
              shape?: "rectangular" | "pill" | "circle" | "square";
              width?: number;
              text?: "signin_with" | "signup_with" | "continue_with" | "signin";
            }
          ) => void;
        };
      };
    };
  }
}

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
  const [cooling, startOn429] = useCooldown();
  const [googleSubmitting, setGoogleSubmitting] = useState(false);
  const googleButtonRef = useRef<HTMLDivElement>(null);
  const googleClientId = process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID;

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<FormValues>({ resolver: zodResolver(schema) });

  async function onSubmit(values: FormValues) {
    setSubmitting(true);
    try {
      const result = await authApi.login(values);
      setAuth(result.user, result.token);
      toast.success(`Bienvenido, ${result.user.name || result.user.email}`);
      router.push(next || (isStaff(result.user.role) ? "/admin" : "/tienda"));
    } catch (err) {
      toast.error(getApiErrorMessage(err));
      startOn429(err);
    } finally {
      setSubmitting(false);
    }
  }

  useEffect(() => {
    if (!googleClientId || !googleButtonRef.current) return;

    const scriptId = "google-identity-services";
    const clientId = googleClientId;

    function renderGoogleButton() {
      if (!window.google || !googleButtonRef.current) return;
      googleButtonRef.current.innerHTML = "";
      window.google.accounts.id.initialize({
        client_id: clientId,
        callback: async (response) => {
          if (!response.credential) {
            toast.error("No se recibió la credencial de Google");
            return;
          }

          setGoogleSubmitting(true);
          try {
            const result = await authApi.googleLogin({ credential: response.credential });
            setAuth(result.user, result.token);
            toast.success(`Bienvenido, ${result.user.name || result.user.email}`);
            router.push(next || (isStaff(result.user.role) ? "/admin" : "/tienda"));
          } catch (err) {
            toast.error(getApiErrorMessage(err));
            startOn429(err);
          } finally {
            setGoogleSubmitting(false);
          }
        },
      });
      window.google.accounts.id.renderButton(googleButtonRef.current, {
        theme: "outline",
        size: "large",
        shape: "pill",
        text: "continue_with",
        width: googleButtonRef.current.offsetWidth || 320,
      });
    }

    if (document.getElementById(scriptId)) {
      renderGoogleButton();
      return;
    }

    const script = document.createElement("script");
    script.id = scriptId;
    script.src = "https://accounts.google.com/gsi/client";
    script.async = true;
    script.defer = true;
    script.onload = renderGoogleButton;
    document.head.appendChild(script);
  }, [googleClientId, next, router, setAuth, startOn429]);

  return (
    <div className="rounded-[28px] border border-white/60 bg-white/45 p-5 shadow-[0_28px_80px_rgba(43,27,20,0.12),inset_0_1px_0_rgba(255,255,255,0.75)] backdrop-blur-2xl sm:p-6">
      <div className="mb-5 flex items-start justify-between gap-4">
        <div>
          <p className="font-mono text-[11px] uppercase tracking-[0.22em] text-tueste">
            Bienvenido de vuelta
          </p>
          <h1 className="mt-1.5 font-display text-3xl font-medium tracking-tight text-espresso">
            Ingresa a tu cuenta
          </h1>
        </div>
        <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-tueste-oscuro text-pergamino shadow-[0_14px_34px_rgba(74,40,24,0.28)]">
          <Coffee className="h-5 w-5" />
        </span>
      </div>

      <form onSubmit={handleSubmit(onSubmit)} className="flex flex-col gap-3.5">
        <Input
          label="Email"
          type="email"
          placeholder="tu@email.com"
          error={errors.email?.message}
          className="h-11 rounded-2xl border-tueste/20 bg-pergamino/80 px-4 shadow-[inset_0_1px_0_rgba(255,255,255,0.8)] focus:border-tueste"
          {...register("email")}
        />
        <Input
          label="Contraseña"
          type="password"
          placeholder="••••••••"
          error={errors.password?.message}
          className="h-11 rounded-2xl border-tueste/20 bg-pergamino/80 px-4 shadow-[inset_0_1px_0_rgba(255,255,255,0.8)] focus:border-tueste"
          {...register("password")}
        />
        <Button
          type="submit"
          size="lg"
          fullWidth
          loading={submitting}
          disabled={cooling}
          className="mt-1 rounded-[999px] border-tueste-oscuro bg-tueste-oscuro text-pergamino shadow-[0_18px_45px_rgba(74,40,24,0.22)] transition-all duration-300 hover:-translate-y-0.5 hover:bg-tueste hover:shadow-[0_22px_55px_rgba(74,40,24,0.28)] active:translate-y-0 active:scale-[0.98]"
        >
          Ingresar
        </Button>
      </form>

      <div className="my-4 flex items-center gap-3">
        <span className="h-px flex-1 bg-tueste/15" />
        <span className="font-mono text-[10px] uppercase tracking-wider text-espresso/40">
          o continúa con
        </span>
        <span className="h-px flex-1 bg-tueste/15" />
      </div>

      {googleClientId ? (
        <div
          ref={googleButtonRef}
          className={googleSubmitting || cooling ? "pointer-events-none opacity-60" : ""}
        />
      ) : (
        <p className="rounded-2xl bg-miel/10 px-3 py-2 text-center text-xs text-espresso/55">
          Configura <span className="font-mono">NEXT_PUBLIC_GOOGLE_CLIENT_ID</span> para activar Google Login.
        </p>
      )}

      <p className="mt-4 text-center text-sm text-espresso/60">
        ¿No tienes cuenta?{" "}
        <Link href="/registro" className="font-semibold text-tueste-oscuro hover:underline">
          Regístrate
        </Link>
      </p>

      <div className="mt-5 rounded-3xl border border-tueste/15 bg-pergamino/65 p-3 shadow-[inset_0_1px_0_rgba(255,255,255,0.7)]">
        <p className="flex items-center gap-2 font-mono text-[10px] uppercase tracking-wider text-espresso/45">
          <Sparkles className="h-3.5 w-3.5 text-miel" />
          Cuentas de prueba (seed)
        </p>
        <ul className="mt-1.5 grid gap-1 text-xs text-espresso/58">
          <li>cliente@test.com / test123</li>
          <li>admin@coffeevibes.com / admin123</li>
        </ul>
      </div>
    </div>
  );
}
