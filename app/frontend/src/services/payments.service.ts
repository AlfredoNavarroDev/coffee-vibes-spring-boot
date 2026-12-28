import { api } from "@/lib/api-client";
import type { ApiSuccess, CreatePreferenceResponse, Payment } from "@/types";

export const paymentsApi = {
  async createPreference(orderId: number) {
    const { data } = await api.post<ApiSuccess<CreatePreferenceResponse>>(
      "/payments/create-preference",
      { orderId }
    );
    return data.data;
  },

  async getByOrder(orderId: number) {
    const { data } = await api.get<ApiSuccess<Payment>>(
      `/payments/${orderId}`
    );
    return data.data;
  },

  async verifyPayment(orderId: number) {
    // orderStatus is Mercado Pago's raw charge status, not the order's; only sent when a charge was found.
    const { data } = await api.post<
      ApiSuccess<{ status: string; orderStatus?: string; message?: string }>
    >(`/payments/verify/${orderId}`);
    return data.data;
  },
};
