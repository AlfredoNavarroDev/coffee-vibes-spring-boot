import { api } from "@/lib/api-client";
import type { ApiSuccess, NoteSeverity, PlatformNote } from "@/types";

export interface CreatePlatformNotePayload {
  title: string;
  content: string;
  severity: NoteSeverity;
}

export const platformNotesApi = {
  async list() {
    const { data } = await api.get<ApiSuccess<PlatformNote[]>>("/platform-notes");
    return data.data;
  },

  async create(payload: CreatePlatformNotePayload) {
    const { data } = await api.post<ApiSuccess<PlatformNote>>(
      "/platform-notes",
      payload
    );
    return data.data;
  },
};
