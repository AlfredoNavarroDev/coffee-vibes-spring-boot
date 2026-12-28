"use client";

import { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { z } from "zod";
import { toast } from "sonner";
import { authApi } from "@/services/auth.service";
import { useAuthStore } from "@/store/auth.store";
import { getApiErrorMessage } from "@/lib/api-client";
import { useCooldown } from "@/hooks/use-cooldown";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import { Coffee } from "lucide-react";

const schema = z.object({
  name: z.string().min(1, "El nombre es requerido"),
  email: z.string().email("Ingresa un email válido"),
  password: z.string().min(6, "La contraseña debe tener al menos 6 caracteres"),
});

type FormValues = z.infer<typeof schema>;

export function RegisterForm() {
  const router = useRouter();
  const setAuth = useAuthStore((s) => s.setAuth);
  const [submitting, setSubmitting] = useState(false);
  const [cooling, startOn429] = useCooldown();

  const {
    register,
    handleSubmit,
    formState: { errors },
  } = useForm<FormValues>({ resolver: zodResolver(schema) });

  async function onSubmit(values: FormValues) {
    setSubmitting(true);
    try {
      const result = await authApi.register(values);
      setAuth(result.user, result.token);
      toast.success("Cuenta creada. ¡Bienvenido a Coffee Vibes!");
      router.push("/tienda");
    } catch (err) {
      toast.error(getApiErrorMessage(err));
      startOn429(err);
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="rounded-[28px] border border-white/60 bg-white/45 p-5 shadow-[0_28px_80px_rgba(43,27,20,0.12),inset_0_1px_0_rgba(255,255,255,0.75)] backdrop-blur-2xl sm:p-6">
      <div className="mb-5 flex items-start justify-between gap-4">
        <div>
          <p className="font-mono text-[11px] uppercase tracking-[0.22em] text-tueste">
            Únete
          </p>
          <h1 className="mt-1.5 font-display text-3xl font-medium tracking-tight text-espresso">
            Crea tu cuenta
          </h1>
        </div>
        <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-tueste-oscuro text-pergamino shadow-[0_14px_34px_rgba(74,40,24,0.28)]">
          <Coffee className="h-5 w-5" />
        </span>
      </div>

      <form onSubmit={handleSubmit(onSubmit)} className="flex flex-col gap-3.5">
        <Input
          label="Nombre"
          placeholder="Tu nombre"
          error={errors.name?.message}
          className="h-11 rounded-2xl border-tueste/20 bg-pergamino/80 px-4 shadow-[inset_0_1px_0_rgba(255,255,255,0.8)] focus:border-tueste"
          {...register("name")}
        />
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
          placeholder="Mínimo 6 caracteres"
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
          Crear cuenta
        </Button>
      </form>

      <p className="mt-4 text-center text-sm text-espresso/60">
        ¿Ya tienes cuenta?{" "}
        <Link href="/login" className="font-semibold text-tueste-oscuro hover:underline">
          Ingresa aquí
        </Link>
      </p>
    </div>
  );
}
