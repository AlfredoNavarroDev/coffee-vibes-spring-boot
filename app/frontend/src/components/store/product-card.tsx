import Link from "next/link";
import Image from "next/image";
import { Coffee } from "lucide-react";
import type { Product } from "@/types";
import { formatMoney } from "@/lib/utils";
import { StockBar } from "@/components/ui/stock-bar";

export function ProductCard({ product }: { product: Product }) {
  const priceFrom = product.hasSizes && product.sizes?.length
    ? Math.min(...product.sizes.map((s) => Number(s.price)))
    : Number(product.basePrice);

  return (
    <Link
      href={`/tienda/${product.id}`}
      className="group flex min-h-full flex-col overflow-hidden rounded-[28px] bg-[#f2f1ef] p-3 text-center shadow-[0_18px_45px_rgba(43,27,20,0.08)] transition-all duration-300 ease-out hover:-translate-y-1 hover:bg-white hover:shadow-[0_24px_60px_rgba(43,27,20,0.14)] active:translate-y-0 active:scale-[0.98]"
    >
      <div className="relative aspect-square w-full overflow-hidden rounded-[22px] bg-espresso">
        {product.imageUrl ? (
          <Image
            src={product.imageUrl}
            alt={product.name}
            fill
            sizes="(max-width: 768px) 50vw, 25vw"
            className="object-cover transition-transform duration-500 ease-out group-hover:scale-[1.06]"
            unoptimized
          />
        ) : (
          <div className="flex h-full items-center justify-center">
            <Coffee className="h-10 w-10 text-pergamino/45" />
          </div>
        )}
        <span className="absolute left-3 top-3 rounded-full bg-white/85 px-2.5 py-1 font-mono text-[9px] uppercase tracking-wider text-espresso/60 shadow-sm backdrop-blur-md">
          {product.category?.name ?? product.productType}
        </span>
      </div>

      <div className="flex flex-1 flex-col items-center px-2 pb-2 pt-3">
        <span className="mb-2 h-1 w-12 rounded-full bg-tueste" />
        <h3 className="line-clamp-2 font-display text-base font-semibold leading-snug text-espresso">
          {product.name}
        </h3>
        {product.description && (
          <p className="mt-1 line-clamp-2 text-[12px] leading-relaxed text-espresso/50">
            {product.description}
          </p>
        )}
        <div className="mt-3">
          <span className="rounded-full bg-pergamino px-3 py-1 font-mono text-sm font-semibold text-tueste-oscuro">
            {product.hasSizes ? "Desde " : ""}
            {formatMoney(priceFrom)}
          </span>
        </div>
        <div className="mt-auto pt-3">
          <StockBar stock={product.stock} />
        </div>
      </div>
    </Link>
  );
}

export function ProductCardSkeleton() {
  return (
    <div className="flex flex-col overflow-hidden rounded-[28px] bg-[#f2f1ef] p-3">
      <div className="aspect-square w-full animate-pulse rounded-[22px] bg-pergamino-2" />
      <div className="flex flex-col items-center gap-2 px-2 pb-2 pt-3">
        <div className="h-1 w-12 animate-pulse rounded-full bg-tueste/40" />
        <div className="h-4 w-3/4 animate-pulse rounded bg-pergamino-2" />
        <div className="h-3 w-full animate-pulse rounded bg-pergamino-2" />
        <div className="h-6 w-20 animate-pulse rounded-full bg-pergamino-2" />
      </div>
    </div>
  );
}
