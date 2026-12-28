"use client";

import { useCallback, useEffect, useState } from "react";
import { ApiRequestError } from "@/lib/api-client";

/** Bloquea un formulario unos segundos cuando el backend responde 429. */
export function useCooldown(ms = 15000) {
  const [cooling, setCooling] = useState(false);

  useEffect(() => {
    if (!cooling) return;
    const id = setTimeout(() => setCooling(false), ms);
    return () => clearTimeout(id);
  }, [cooling, ms]);

  const startOn429 = useCallback((err: unknown) => {
    if (err instanceof ApiRequestError && err.status === 429) setCooling(true);
  }, []);

  return [cooling, startOn429] as const;
}
