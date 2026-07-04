import Link from "next/link";
import { ArrowRight } from "lucide-react";
import { ButtonLink } from "@/components/ui/button";
import { FeaturedProducts } from "@/components/store/featured-products";
import { CategoryStrip } from "@/components/store/category-strip";
import { cn } from "@/lib/utils";

export default function HomePage() {
  return (
    <div>
      {/* ─── Hero ─── */}
      <section className="relative min-h-[calc(100svh-4rem)] overflow-hidden bg-[#d8c8aa]">
        <div
          className="absolute inset-0 bg-cover bg-center sm:bg-[center_45%]"
          style={{ backgroundImage: "url('/images/home-hero-coffee.png')" }}
          aria-hidden="true"
        />
        <div className="absolute inset-0 bg-[linear-gradient(90deg,rgba(37,23,16,0.62)_0%,rgba(37,23,16,0.28)_42%,rgba(37,23,16,0.08)_72%)]" />
        <div className="absolute inset-x-0 bottom-0 h-36 bg-gradient-to-t from-crudo/95 to-transparent" />

        <div className="relative mx-auto flex min-h-[calc(100svh-4rem)] max-w-6xl flex-col justify-center px-4 py-16 sm:px-6 md:py-20">
          <div className="max-w-2xl pt-8 text-pergamino">
            <p className="relative mb-5 translate-x-0 translate-y-0 font-mono text-[11px] uppercase tracking-wider text-pergamino/75 sm:translate-x-0 sm:translate-y-0 lg:-translate-x-17 lg:translate-y-0">
              Lote actual · Chanchamayo, Junín
            </p>

            <h1 className="font-display text-balance font-semibold leading-none text-white">
              {/* Ajusta cada linea con translate-x / translate-y sin mover el resto del hero. */}
              <span
                className="relative block translate-x-0 translate-y-0 whitespace-nowrap text-[48px] font-black uppercase tracking-[0.02em] sm:translate-x-0 sm:translate-y-0 sm:text-[72px] lg:-translate-x-18 lg:translate-y-0 lg:text-[65px]"
                style={{ fontFamily: "var(--font-hero)" }}
              >
                Cafe que se sirve
              </span>
              <span className="relative block translate-x-0 translate-y-0 text-[48px] sm:translate-x-0 sm:translate-y-0 sm:text-[72px] lg:translate-x-193 lg:translate-y-22 lg:text-[65px]">
                <span
                  className="font-black uppercase tracking-[0.02em]"
                  style={{ fontFamily: "var(--font-hero)" }}
                >
                  con su
                </span>{" "}
                <span className="relative inline-block translate-x-0 translate-y-0 font-display text-[48px] text-tueste-oscuro sm:translate-x-0 sm:translate-y-0 sm:text-[72px] lg:-translate-x-1 lg:translate-y-0 lg:text-[98px]">
                  <span
                    aria-hidden="true"
                    className="absolute left-2 top-2 -z-10 text-white/90 sm:left-2 sm:top-1.5"
                  >
                    ORIGEN
                  </span>
                  <span className="relative">ORIGEN</span>
                </span>
              </span>
            </h1>

            <p className="relative mt-5 max-w-lg translate-x-0 translate-y-0 text-balance font-mono text-sm uppercase tracking-wider text-pergamino/80 sm:translate-x-0 sm:translate-y-0 sm:text-base lg:-translate-x-[68px] lg:translate-y-[34px]">
              Café recién preparado, granos de origen y pedidos listos para
              delivery o recojo en tienda.
            </p>

            <div className="relative mt-8 flex translate-x-0 translate-y-0 flex-wrap items-center gap-3 sm:translate-x-0 sm:translate-y-0 lg:-translate-x-[68px] lg:translate-y-[20px]">
              <ButtonLink
                href="/tienda"
                size="lg"
                className="group rounded-[999px] border border-white/40 bg-white/15 px-8 text-white shadow-[0_18px_45px_rgba(43,27,20,0.22),inset_0_1px_0_rgba(255,255,255,0.55)] backdrop-blur-xl transition-all duration-300 ease-out hover:-translate-y-0.5 hover:scale-[1.03] hover:border-white/65 hover:bg-white/25 hover:text-white hover:shadow-[0_22px_55px_rgba(43,27,20,0.28),inset_0_1px_0_rgba(255,255,255,0.7)] active:translate-y-0 active:scale-[0.97]"
              >
                Ver catálogo
                <ArrowRight className="h-4 w-4 transition-transform duration-300 ease-out group-hover:translate-x-1 group-active:translate-x-0" />
              </ButtonLink>
            </div>
          </div>
        </div>
      </section>

      {/* ─── Categorías ─── */}
      <section className="mx-auto max-w-6xl px-4 py-20 sm:px-6">
        <SectionHeading
          eyebrow="Explora"
          title="Encuentra tu categoría"
          align="center"
        />
        <CategoryStrip />
      </section>

      {/* ─── Destacados ─── */}
      <section className="mx-auto max-w-6xl px-4 py-14 sm:px-6">
        <SectionHeading
          eyebrow="Recién tostado"
          title="Lo más pedido esta semana"
          action={
            <Link
              href="/tienda"
              className="hidden font-mono text-[12px] uppercase tracking-wider text-tueste-oscuro hover:underline sm:flex items-center gap-1"
            >
              Ver todo <ArrowRight className="h-3.5 w-3.5" />
            </Link>
          }
        />
        <FeaturedProducts />
      </section>
    </div>
  );
}

function SectionHeading({
  eyebrow,
  title,
  action,
  align = "left",
}: {
  eyebrow: string;
  title: string;
  action?: React.ReactNode;
  align?: "left" | "center";
}) {
  return (
    <div
      className={cn(
        "mb-7 flex items-end justify-between gap-4",
        align === "center" && "flex-col items-center text-center"
      )}
    >
      <div>
        <p className="font-mono text-[11px] uppercase tracking-wider text-tueste">
          {eyebrow}
        </p>
        <h2 className="mt-1 font-display text-2xl font-medium tracking-tight text-espresso sm:text-3xl">
          {title}
        </h2>
      </div>
      {action}
    </div>
  );
}
