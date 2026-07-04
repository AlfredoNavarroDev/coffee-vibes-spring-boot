"use client";

import { useEffect } from "react";
import { AlertTriangle, RotateCcw } from "lucide-react";
import { Button, ButtonLink } from "@/components/ui/button";

export default function Error({
  error,
  reset,
}: {
  error: Error & { digest?: string };
  reset: () => void;
}) {
  useEffect(() => {
    console.error(error);
  }, [error]);

  return (
    <main className="flex min-h-screen items-center justify-center bg-crudo px-5 py-12">
      <section className="glass-panel max-w-md rounded-md border border-white/50 px-6 py-10 text-center">
        <AlertTriangle className="mx-auto h-10 w-10 text-rojo-error" />
        <p className="mt-5 font-mono text-[11px] uppercase tracking-wider text-espresso/45">
          Error inesperado
        </p>
        <h1 className="mt-2 font-display text-3xl font-medium text-espresso">
          Algo salió mal
        </h1>
        <p className="mt-3 text-sm leading-6 text-espresso/60">
          No pudimos cargar esta sección. Puedes intentar nuevamente o regresar a la tienda.
        </p>
        <div className="mt-7 flex flex-col justify-center gap-2 sm:flex-row">
          <Button onClick={reset}>
            <RotateCcw className="h-4 w-4" />
            Reintentar
          </Button>
          <ButtonLink href="/" variant="outline">
            Ir al inicio
          </ButtonLink>
        </div>
      </section>
    </main>
  );
}
