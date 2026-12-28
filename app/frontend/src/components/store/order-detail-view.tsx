"use client";

import Link from "next/link";
import { useState, useEffect, useRef } from "react";
import { toast } from "sonner";
import { ChevronLeft, MapPin, Store } from "lucide-react";
import { useAsyncData } from "@/hooks/use-async-data";
import { ordersApi } from "@/services/orders.service";
import { paymentsApi } from "@/services/payments.service";
import { getApiErrorMessage } from "@/lib/api-client";
import { LoadingState, ErrorState } from "@/components/ui/states";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { OrderTimeline } from "@/components/store/order-timeline";
import { formatDate, formatMoney } from "@/lib/utils";
import {
  ORDER_STATUS_LABEL,
  ORDER_STATUS_STYLE,
  PAYMENT_STATUS_LABEL,
  SIZE_LABEL,
} from "@/lib/order-status";

export function OrderDetailView({ orderId }: { orderId: number }) {
  const { data: order, loading, error, refetch } = useAsyncData(
    () => ordersApi.get(orderId),
    [orderId]
  );
  const [retryingPayment, setRetryingPayment] = useState(false);
  const [verifying, setVerifying] = useState(false);
  const deadlineRef = useRef<number | null>(null);
  // Último resultado de verify: un cobro rechazado anterior no debe recargar en cada sondeo.
  const lastSeenRef = useRef<string | null>(null);

  const status = order?.status;
  const paymentStatus = order?.payment?.status;
  // Cobro creado en Mercado Pago que aún no se decide: no se debe pagar de nuevo.
  const inReview = paymentStatus === "PENDING" && !!order?.payment?.mpPaymentId;

  // Sondeo: cada 15 s durante 5 minutos, y recarga solo si algo cambió
  // (recargar pone la vista en "Cargando" y reinicia este efecto).
  useEffect(() => {
    if (status !== "PENDING" || !paymentStatus) return;
    const interval = setInterval(async () => {
      deadlineRef.current ??= Date.now() + 5 * 60_000;
      if (Date.now() >= deadlineRef.current) {
        clearInterval(interval);
        return;
      }
      try {
        const result = await paymentsApi.verifyPayment(orderId);
        const newReview = result.status === "PENDING" && !!result.orderStatus && !inReview;
        const changed = result.status !== paymentStatus && result.status !== lastSeenRef.current;
        lastSeenRef.current = result.status;
        if (changed || newReview) refetch();
      } catch {
        // ignorar errores de polling
      }
    }, 15_000);
    return () => clearInterval(interval);
  }, [status, paymentStatus, inReview, orderId, refetch]);

  // Cuando el estado cambia de PENDING a PAID, mostramos notificación
  const wasPending = useRef(false);
  useEffect(() => {
    if (!status) return;
    if (wasPending.current && status === "PAID") {
      toast.success("¡Pago confirmado! Tu pedido ya está en proceso.", {
        id: "payment-confirmed",
      });
    }
    wasPending.current = status === "PENDING";
  }, [status]);

  async function handleRetryPayment() {
    setRetryingPayment(true);
    try {
      const preference = await paymentsApi.createPreference(orderId);
      const url = preference.initPoint || preference.sandboxInitPoint;
      if (url) window.location.href = url;
    } catch (err) {
      const message = getApiErrorMessage(err);
      if (message === "Tu pago está en revisión") {
        toast.info(message);
        refetch();
      } else {
        toast.error(message);
      }
    } finally {
      setRetryingPayment(false);
    }
  }

  if (loading) return <LoadingState label="Cargando tu pedido..." />;
  if (error) return <ErrorState message={error} onRetry={refetch} />;
  if (!order) return null;

  const refundPending =
    order.status === "CANCELLED" && order.payment?.status === "APPROVED";

  return (
    <div>
      <Link
        href="/pedidos"
        className="mb-6 inline-flex items-center gap-1.5 font-mono text-[11px] uppercase tracking-wider text-espresso/55 hover:text-tueste-oscuro"
      >
        <ChevronLeft className="h-3.5 w-3.5" />
        Mis pedidos
      </Link>

      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <p className="font-mono text-[11px] text-espresso/45">
            Pedido #{String(order.id).padStart(4, "0")}
          </p>
          <h1 className="mt-1 font-display text-2xl font-medium tracking-tight text-espresso">
            {formatDate(order.createdAt)}
          </h1>
        </div>
        <Badge className={ORDER_STATUS_STYLE[order.status]}>
          {ORDER_STATUS_LABEL[order.status]}
        </Badge>
      </div>

      <div className="mt-8 rounded-sm border border-linea bg-pergamino p-5">
        <OrderTimeline status={order.status} />
      </div>

      {order.status === "PENDING" && (
        <div className="mt-4 rounded-sm border border-miel bg-miel-claro/10 px-4 py-3">
          <p className="text-sm text-tueste-oscuro">
            {inReview
              ? "Tu pago está en revisión. Vuelve a esta página para ver el resultado."
              : "Este pedido aún no tiene un pago confirmado."}
          </p>
          <div className="mt-3 flex gap-2">
            {!inReview && (
              <Button size="sm" loading={retryingPayment} onClick={handleRetryPayment}>
                Pagar ahora
              </Button>
            )}
            <Button
              size="sm"
              variant="outline"
              loading={verifying}
              onClick={async () => {
                setVerifying(true);
                try {
                  const result = await paymentsApi.verifyPayment(orderId);
                  refetch();
                  if (result.status === "APPROVED") {
                    toast.success("¡Pago confirmado!", { id: "payment-confirmed" });
                  } else if (result.status === "PENDING") {
                    toast.info(
                      result.message ||
                        (result.orderStatus
                          ? "Tu pago está en revisión"
                          : "Aún no se detecta el pago. Vuelve a intentar después de pagar.")
                    );
                  } else if (result.status === "REJECTED" || result.status === "REFUNDED") {
                    toast.error("El pago fue rechazado.");
                  } else if (result.status === "CANCELLED") {
                    toast.info("El pedido está cancelado.");
                  } else {
                    toast.info("El estado del pedido cambió.");
                  }
                } catch (err) {
                  toast.error(getApiErrorMessage(err));
                } finally {
                  setVerifying(false);
                }
              }}
            >
              Ya pagué, verificar
            </Button>
          </div>
        </div>
      )}

      <div className="mt-6 grid gap-6 sm:grid-cols-2">
        <div className="rounded-sm border border-linea bg-pergamino p-4">
          <p className="flex items-center gap-2 font-mono text-[11px] uppercase tracking-wider text-espresso/50">
            {order.deliveryType === "DELIVERY" ? (
              <MapPin className="h-3.5 w-3.5" />
            ) : (
              <Store className="h-3.5 w-3.5" />
            )}
            {order.deliveryType === "DELIVERY" ? "Entrega a domicilio" : "Recojo en tienda"}
          </p>
          {order.address ? (
            <p className="mt-2 text-sm text-espresso/75">
              {order.address.street}, {order.address.city}
              {order.address.reference && (
                <span className="block text-xs text-espresso/50">
                  {order.address.reference}
                </span>
              )}
            </p>
          ) : (
            <p className="mt-2 text-sm text-espresso/55">
              Recojo en el local principal.
            </p>
          )}
        </div>

        <div className="rounded-sm border border-linea bg-pergamino p-4">
          <p className="font-mono text-[11px] uppercase tracking-wider text-espresso/50">
            Pago
          </p>
          {order.payment ? (
            <>
              <div className="mt-2 flex items-center justify-between">
                <span className="text-sm text-espresso/75">
                  {refundPending
                    ? "Reembolso pendiente"
                    : PAYMENT_STATUS_LABEL[order.payment.status]}
                </span>
                <span className="font-mono text-sm font-semibold text-tueste-oscuro">
                  {formatMoney(order.payment.amount)}
                </span>
              </div>
              {refundPending && (
                <p className="mt-2 text-xs text-espresso/55">
                  Este pedido se canceló. El reembolso se gestiona aparte.
                </p>
              )}
            </>
          ) : (
            <p className="mt-2 text-sm text-espresso/55">Sin registro de pago aún.</p>
          )}
        </div>
      </div>

      {order.notes && (
        <div className="mt-6 rounded-sm border border-linea-fuerte bg-pergamino-2 p-4">
          <p className="font-mono text-[11px] uppercase tracking-wider text-espresso/45">
            Notas
          </p>
          <p className="mt-1 text-sm text-espresso/70">{order.notes}</p>
        </div>
      )}

      <div className="mt-8">
        <p className="mb-3 font-mono text-[11px] uppercase tracking-wider text-espresso/55">
          Productos
        </p>
        <div className="flex flex-col gap-2">
          {order.items.map((item) => (
            <div
              key={item.id}
              className="flex items-center justify-between gap-3 rounded-sm border border-linea bg-pergamino p-3.5"
            >
              <div>
                <p className="text-sm font-medium text-espresso">
                  {item.quantity}× {item.product?.name}
                  {item.productSize && (
                    <span className="ml-1.5 font-mono text-xs text-espresso/50">
                      ({SIZE_LABEL[item.productSize.size]})
                    </span>
                  )}
                </p>
                {item.modifiers && item.modifiers.length > 0 && (
                  <p className="mt-0.5 text-xs text-espresso/55">
                    {item.modifiers.map((m) => m.modifier?.name).join(", ")}
                  </p>
                )}
              </div>
              <span className="font-mono text-sm text-espresso/80">
                {formatMoney(item.totalPrice)}
              </span>
            </div>
          ))}
        </div>
      </div>

      <div className="mt-6 rounded-sm border border-linea bg-pergamino p-5">
        <div className="flex justify-between text-sm text-espresso/70">
          <span>Subtotal</span>
          <span className="font-mono">{formatMoney(order.subtotal)}</span>
        </div>
        <div className="mt-1.5 flex justify-between text-sm text-espresso/70">
          <span>Envío</span>
          <span className="font-mono">{formatMoney(order.deliveryFee)}</span>
        </div>
        <div className="dash-line my-3" />
        <div className="flex justify-between">
          <span className="font-display text-base font-medium text-espresso">Total</span>
          <span className="font-mono text-lg font-semibold text-tueste-oscuro">
            {formatMoney(order.total)}
          </span>
        </div>
      </div>
    </div>
  );
}
