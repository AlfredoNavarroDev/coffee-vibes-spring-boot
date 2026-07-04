import { SearchX } from "lucide-react";
import { ButtonLink } from "@/components/ui/button";

export default function NotFound() {
  return (
    <main className="flex min-h-screen items-center justify-center bg-crudo px-5 py-12">
      <section className="glass-panel max-w-md rounded-md border border-white/50 px-6 py-10 text-center">
        <SearchX className="mx-auto h-10 w-10 text-tueste" />
        <p className="mt-5 font-mono text-[11px] uppercase tracking-wider text-espresso/45">
          Error 404
        </p>
        <h1 className="mt-2 font-display text-3xl font-medium text-espresso">
          Página no encontrada
        </h1>
        <p className="mt-3 text-sm leading-6 text-espresso/60">
          La ruta que intentas abrir no existe o ya no está disponible.
        </p>
        <ButtonLink href="/" className="mt-7">
          Volver al inicio
        </ButtonLink>
      </section>
    </main>
  );
}
