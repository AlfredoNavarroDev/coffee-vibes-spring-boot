"use client";

import { useEffect } from "react";
import { AlertOctagon } from "lucide-react";

export default function GlobalError({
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
    <html lang="es">
      <body>
        <main className="flex min-h-screen items-center justify-center bg-[#f7f3ec] px-5 py-12 font-sans text-[#2b1b14]">
          <section className="max-w-md rounded-md border border-[#e2d6c3] bg-[#fbf8f2] px-6 py-10 text-center shadow-sm">
            <AlertOctagon className="mx-auto h-10 w-10 text-[#a33b2e]" />
            <p className="mt-5 text-xs uppercase tracking-wider text-[#2b1b14]/45">
              Fallo global
            </p>
            <h1 className="mt-2 text-3xl font-semibold">No se pudo renderizar la app</h1>
            <p className="mt-3 text-sm leading-6 text-[#2b1b14]/60">
              Ocurrió un problema crítico. Intenta recargar la aplicación.
            </p>
            <button
              onClick={reset}
              className="mt-7 inline-flex h-11 items-center justify-center rounded-sm border border-[#4a2818] bg-[#4a2818] px-5 text-sm font-medium text-[#fbf8f2]"
            >
              Reintentar
            </button>
          </section>
        </main>
      </body>
    </html>
  );
}
