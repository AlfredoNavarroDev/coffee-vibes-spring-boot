import { api } from "@/lib/api-client";
import type { ApiSuccess, User } from "@/types";

export const usersApi = {
  async list() {
    const { data } = await api.get<ApiSuccess<User[]>>("/users");
    return data.data;
  },
};
