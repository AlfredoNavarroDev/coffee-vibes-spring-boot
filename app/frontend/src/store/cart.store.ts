"use client";

import { create } from "zustand";
import { persist } from "zustand/middleware";
import type { Product, ProductModifier, ProductSize } from "@/types";

export interface CartLine {
  // Identificador único de la línea en el carrito (no del producto)
  lineId: string;
  productId: number;
  productName: string;
  productImage: string | null;
  productSizeId: number | null;
  sizeLabel: string | null;
  unitPrice: number; // basePrice o precio de tamaño, SIN modificadores
  modifiers: { modifierId: number; name: string; extraPrice: number }[];
  quantity: number;
  maxStock: number;
}

export const MAX_LINES = 20;
export const MAX_QUANTITY = 100;
export const MAX_MODIFIERS = 20;

/** Máximo para una línea: el stock es del producto, así que descuenta sus otras líneas. */
export function lineMax(
  lines: CartLine[],
  line: Pick<CartLine, "lineId" | "productId" | "maxStock">
) {
  const others = lines
    .filter((l) => l.productId === line.productId && l.lineId !== line.lineId)
    .reduce((sum, l) => sum + l.quantity, 0);
  return Math.max(0, Math.min(MAX_QUANTITY, line.maxStock - others));
}

interface CartState {
  lines: CartLine[];
  addItem: (input: {
    product: Product;
    size: ProductSize | null;
    modifiers: ProductModifier[];
    quantity: number;
  }) => number; // unidades agregadas
  removeLine: (lineId: string) => void;
  updateQuantity: (lineId: string, quantity: number) => void;
  clear: () => void;
  totalItems: () => number;
  subtotal: () => number;
}

function lineKey(productId: number, sizeId: number | null, modifierIds: number[]) {
  return `${productId}::${sizeId ?? "none"}::${[...modifierIds].sort().join(",")}`;
}

export function lineUnitTotal(line: CartLine) {
  const modsTotal = line.modifiers.reduce((sum, m) => sum + m.extraPrice, 0);
  return line.unitPrice + modsTotal;
}

export function lineTotal(line: CartLine) {
  return lineUnitTotal(line) * line.quantity;
}

export const useCartStore = create<CartState>()(
  persist(
    (set, get) => ({
      lines: [],

      addItem: ({ product, size, modifiers, quantity }) => {
        const modifierIds = modifiers.map((m) => m.id);
        const key = lineKey(product.id, size?.id ?? null, modifierIds);

        // El stock recién leído vale para todas las líneas del producto
        const lines = get().lines.map((l) =>
          l.productId === product.id ? { ...l, maxStock: product.stock } : l
        );
        const existing = lines.find((l) => l.lineId === key);
        const max = lineMax(lines, {
          lineId: key,
          productId: product.id,
          maxStock: product.stock,
        });
        const added =
          !existing && lines.length >= MAX_LINES
            ? 0
            : Math.max(0, Math.min(quantity, max - (existing?.quantity ?? 0)));

        if (existing) {
          set({
            lines: lines.map((l) =>
              l.lineId === key ? { ...l, quantity: l.quantity + added } : l
            ),
          });
        } else if (added > 0) {
          const newLine: CartLine = {
            lineId: key,
            productId: product.id,
            productName: product.name,
            productImage: product.imageUrl,
            productSizeId: size?.id ?? null,
            sizeLabel: size
              ? { SMALL: "Chico", MEDIUM: "Mediano", LARGE: "Grande" }[size.size]
              : null,
            unitPrice: size ? Number(size.price) : Number(product.basePrice),
            modifiers: modifiers.map((m) => ({
              modifierId: m.id,
              name: m.name,
              extraPrice: Number(m.extraPrice),
            })),
            quantity: added,
            maxStock: product.stock,
          };
          set({ lines: [...lines, newLine] });
        } else {
          set({ lines });
        }
        return added;
      },

      removeLine: (lineId) =>
        set((state) => ({ lines: state.lines.filter((l) => l.lineId !== lineId) })),

      updateQuantity: (lineId, quantity) =>
        set((state) => ({
          lines: state.lines
            .map((l) =>
              l.lineId === lineId
                ? { ...l, quantity: Math.max(1, Math.min(quantity, lineMax(state.lines, l))) }
                : l
            )
            .filter((l) => l.quantity > 0),
        })),

      clear: () => set({ lines: [] }),

      totalItems: () => get().lines.reduce((sum, l) => sum + l.quantity, 0),

      subtotal: () => get().lines.reduce((sum, l) => sum + lineTotal(l), 0),
    }),
    { name: "cv_cart" }
  )
);
