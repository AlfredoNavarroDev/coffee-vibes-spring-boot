"use client";

import Link from "next/link";
import { useAsyncData } from "@/hooks/use-async-data";
import { categoriesApi } from "@/services/catalog.service";

export function CategoryStrip() {
  const { data, loading } = useAsyncData(() => categoriesApi.list(), []);

  if (loading) {
    return (
      <div className="mx-auto grid max-w-5xl grid-cols-2 justify-center gap-4 sm:grid-cols-3 lg:grid-cols-5">
        {Array.from({ length: 5 }).map((_, i) => (
          <div
            key={i}
            className="h-40 animate-pulse rounded-[28px] border border-tueste/25 bg-pergamino-2"
          />
        ))}
      </div>
    );
  }

  if (!data || data.length === 0) return null;

  return (
    <div className="mx-auto grid max-w-5xl grid-cols-2 justify-center gap-4 sm:grid-cols-3 lg:grid-cols-5">
      {data.map((cat) => (
        <Link
          key={cat.id}
          href={`/tienda?categoryId=${cat.id}`}
          className="group relative flex h-40 flex-col items-center justify-center overflow-hidden rounded-[28px] border border-tueste/35 bg-[#f2f1ef] px-4 text-center shadow-[0_18px_45px_rgba(43,27,20,0.06)] transition-all duration-300 ease-out hover:scale-[1.04] hover:border-tueste hover:bg-[#f8f5ef] hover:shadow-[0_24px_60px_rgba(43,27,20,0.12)] active:scale-[0.98]"
        >
          <div
            className="pointer-events-none absolute inset-x-0 bottom-0 h-28 bg-[url('/images/coffee-beans-border.png')] bg-[length:175%_auto] bg-bottom bg-no-repeat"
            aria-hidden="true"
          />
          <div className="relative flex min-h-20 flex-col items-center justify-center">
            <p className="font-display text-base font-semibold leading-tight text-espresso drop-shadow-[0_1px_1px_rgba(0,0,0,0.35)]">
              {cat.name}
            </p>
            <p className="mt-1 font-mono text-[11px] uppercase tracking-wider text-espresso/40">
              {cat.products?.length ?? 0} productos
            </p>
          </div>
        </Link>
      ))}
    </div>
  );
}
