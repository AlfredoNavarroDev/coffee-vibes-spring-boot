"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { useCallback, useMemo } from "react";
import { useAsyncData } from "@/hooks/use-async-data";
import { catalogApi, categoriesApi } from "@/services/catalog.service";
import { ProductCard, ProductCardSkeleton } from "@/components/store/product-card";
import { ErrorState, EmptyState } from "@/components/ui/states";
import { cn } from "@/lib/utils";
import { ChevronLeft, ChevronRight } from "lucide-react";

const PRODUCT_TYPES = [
  { value: "", label: "Todos" },
  { value: "grano", label: "Grano" },
  { value: "molido", label: "Molido" },
  { value: "bebida", label: "Bebidas" },
  { value: "accesorio", label: "Accesorios" },
];

export function CatalogView() {
  const router = useRouter();
  const params = useSearchParams();

  const categoryId = params.get("categoryId");
  const productType = params.get("productType") || "";
  const page = Number(params.get("page") || "1");

  const { data: categories } = useAsyncData(() => categoriesApi.list(), []);

  const { data, loading, error, refetch } = useAsyncData(
    () =>
      catalogApi.listProducts({
        categoryId: categoryId ? Number(categoryId) : undefined,
        productType: productType || undefined,
        page,
        limit: 12,
      }),
    [categoryId, productType, page]
  );

  const setParam = useCallback(
    (key: string, value: string | null) => {
      const next = new URLSearchParams(params.toString());
      if (value) next.set(key, value);
      else next.delete(key);
      if (key !== "page") next.delete("page");
      router.push(`/tienda?${next.toString()}`);
    },
    [params, router]
  );

  const activeCategoryName = useMemo(
    () => categories?.find((c) => String(c.id) === categoryId)?.name,
    [categories, categoryId]
  );

  return (
    <div>
      {/* Filtros */}
      <div className="mb-10 flex flex-col items-center gap-4">
        <div className="flex max-w-full flex-wrap justify-center gap-3 rounded-[32px] bg-white/35 p-2 shadow-[0_18px_45px_rgba(43,27,20,0.06),inset_0_1px_0_rgba(255,255,255,0.7)] backdrop-blur-xl">
          {PRODUCT_TYPES.map((t) => (
            <button
              key={t.value}
              onClick={() => setParam("productType", t.value || null)}
              className={cn(
                "rounded-full border px-5 py-2.5 font-mono text-[12px] uppercase tracking-[0.2em] transition-all duration-300 ease-out hover:scale-[1.04] active:scale-[0.96]",
                productType === t.value
                  ? "border-tueste-oscuro bg-tueste-oscuro text-pergamino shadow-[0_12px_28px_rgba(74,40,24,0.25)]"
                  : "border-tueste/25 bg-pergamino/70 text-espresso/58 hover:border-tueste hover:bg-white hover:text-tueste-oscuro"
              )}
            >
              {t.label}
            </button>
          ))}
        </div>

        {categories && categories.length > 0 && (
          <div className="flex max-w-5xl flex-wrap justify-center gap-3">
            <button
              onClick={() => setParam("categoryId", null)}
              className={cn(
                "rounded-2xl border px-5 py-2.5 text-sm transition-all duration-300 ease-out hover:scale-[1.03] active:scale-[0.97]",
                !categoryId
                  ? "border-tueste bg-tueste/10 text-tueste-oscuro shadow-[0_10px_24px_rgba(43,27,20,0.08)]"
                  : "border-tueste/20 bg-pergamino/70 text-espresso/55 hover:border-tueste hover:bg-white hover:text-espresso"
              )}
            >
              Todas las categorías
            </button>
            {categories.map((cat) => (
              <button
                key={cat.id}
                onClick={() => setParam("categoryId", String(cat.id))}
                className={cn(
                  "rounded-2xl border px-5 py-2.5 text-sm transition-all duration-300 ease-out hover:scale-[1.03] active:scale-[0.97]",
                  categoryId === String(cat.id)
                    ? "border-tueste bg-tueste/10 text-tueste-oscuro shadow-[0_10px_24px_rgba(43,27,20,0.08)]"
                    : "border-tueste/20 bg-pergamino/70 text-espresso/55 hover:border-tueste hover:bg-white hover:text-espresso"
                )}
              >
                {cat.name}
              </button>
            ))}
          </div>
        )}
      </div>

      {activeCategoryName && (
        <p className="mb-4 text-sm text-espresso/55">
          Mostrando <span className="font-medium text-espresso">{activeCategoryName}</span>
        </p>
      )}

      {loading && (
        <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4">
          {Array.from({ length: 8 }).map((_, i) => (
            <ProductCardSkeleton key={i} />
          ))}
        </div>
      )}

      {!loading && error && <ErrorState message={error} onRetry={refetch} />}

      {!loading && !error && data && data.products.length === 0 && (
        <EmptyState
          title="No hay productos en este filtro"
          description="Prueba con otra categoría o quita los filtros activos."
        />
      )}

      {!loading && !error && data && data.products.length > 0 && (
        <>
          <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4">
            {data.products.map((product) => (
              <ProductCard key={product.id} product={product} />
            ))}
          </div>

          {data.pagination.totalPages > 1 && (
            <div className="mt-10 flex items-center justify-center gap-3">
              <button
                disabled={page <= 1}
                onClick={() => setParam("page", String(page - 1))}
                className="flex h-9 w-9 items-center justify-center rounded-sm border border-linea-fuerte disabled:opacity-30"
              >
                <ChevronLeft className="h-4 w-4" />
              </button>
              <span className="font-mono text-xs text-espresso/55">
                Página {data.pagination.page} de {data.pagination.totalPages}
              </span>
              <button
                disabled={page >= data.pagination.totalPages}
                onClick={() => setParam("page", String(page + 1))}
                className="flex h-9 w-9 items-center justify-center rounded-sm border border-linea-fuerte disabled:opacity-30"
              >
                <ChevronRight className="h-4 w-4" />
              </button>
            </div>
          )}
        </>
      )}
    </div>
  );
}
