import { Badge } from "@/components/ui/badge";
import { ORDER_STATUS_LABEL, ORDER_STATUS_STYLE, PAYMENT_STATUS_LABEL } from "@/lib/order-status";
import type { Order } from "@/types";

/** El reembolso no cambia el estado del pedido, así que se muestra junto a él. */
export function OrderStatusBadges({ order }: { order: Order }) {
  return (
    <span className="flex flex-wrap items-center gap-2">
      <Badge className={ORDER_STATUS_STYLE[order.status]}>{ORDER_STATUS_LABEL[order.status]}</Badge>
      {order.payment?.status === "REFUNDED" && (
        <Badge className="border-rojo-error bg-rojo-error/10 text-rojo-error">
          {PAYMENT_STATUS_LABEL.REFUNDED}
        </Badge>
      )}
    </span>
  );
}
