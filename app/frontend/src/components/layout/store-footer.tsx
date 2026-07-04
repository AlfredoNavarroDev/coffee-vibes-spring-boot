import Link from "next/link";
import Image from "next/image";
import { AtSign, Coffee, MapPin } from "lucide-react";

export function StoreFooter() {
  return (
    <footer className="relative mt-20 overflow-hidden bg-espresso text-pergamino">
      <Image
        src="/images/footer-floating-beans.png"
        alt=""
        fill
        sizes="100vw"
        className="pointer-events-none absolute inset-0 object-cover object-center opacity-70"
        aria-hidden="true"
      />
      <div className="absolute inset-0 bg-[linear-gradient(90deg,rgba(43,27,20,0.88)_0%,rgba(43,27,20,0.66)_44%,rgba(43,27,20,0.82)_100%)]" />

      <div className="relative mx-auto grid max-w-6xl gap-10 px-4 py-16 sm:px-6 md:grid-cols-[1.2fr_0.8fr_0.9fr]">
        <div>
          <div className="flex items-center gap-2.5">
            <span className="flex h-11 w-11 items-center justify-center rounded-full bg-white/10 backdrop-blur-xl">
              <Coffee className="h-5 w-5 text-miel-claro" />
            </span>
            <span className="font-display text-2xl font-semibold tracking-tight text-white">
              Coffee Vibes
            </span>
          </div>
          <p className="mt-5 max-w-sm text-sm leading-relaxed text-pergamino/72">
            Café de especialidad cultivado en las alturas de Chanchamayo. Tostamos
            en lotes pequeños y servimos cada taza con trazabilidad de origen.
          </p>
          <p className="mt-6 font-mono text-[11px] uppercase tracking-[0.25em] text-miel-claro/80">
            Lote local · tostado en casa
          </p>
        </div>

        <div>
          <p className="font-mono text-[11px] uppercase tracking-wider text-miel-claro">
            Tienda
          </p>
          <ul className="mt-4 flex flex-col gap-3 text-sm text-pergamino/72">
            <li><Link href="/tienda" className="transition-colors hover:text-white">Catálogo completo</Link></li>
            <li><Link href="/pedidos" className="transition-colors hover:text-white">Seguimiento de pedidos</Link></li>
            <li><Link href="/perfil" className="transition-colors hover:text-white">Mis direcciones</Link></li>
          </ul>
        </div>

        <div>
          <p className="font-mono text-[11px] uppercase tracking-wider text-miel-claro">
            Visítanos
          </p>
          <div className="mt-4 flex items-start gap-3 text-sm text-pergamino/72">
            <MapPin className="mt-0.5 h-4 w-4 shrink-0 text-miel-claro" />
            <span>Jr. del Tueste 245, Chosica, Lima</span>
          </div>
          <div className="mt-3 flex items-center gap-3 text-sm text-pergamino/72">
            <AtSign className="h-4 w-4 shrink-0 text-miel-claro" />
            <span>@coffeevibes.pe</span>
          </div>
        </div>
      </div>
      <div className="relative px-4 py-5 sm:px-6">
        <p className="mx-auto max-w-6xl text-center font-mono text-[11px] tracking-wide text-pergamino/45 sm:text-left">
          © {new Date().getFullYear()} Coffee Vibes — Lote local, tostado en casa.
        </p>
      </div>
    </footer>
  );
}
