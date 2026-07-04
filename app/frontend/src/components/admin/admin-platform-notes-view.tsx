"use client";

import { useState } from "react";
import { AlertTriangle, ClipboardList, Info, Siren } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Input, Textarea } from "@/components/ui/input";
import { ErrorState, LoadingState } from "@/components/ui/states";
import { useAsyncData } from "@/hooks/use-async-data";
import { formatDate } from "@/lib/utils";
import {
  platformNotesApi,
  type CreatePlatformNotePayload,
} from "@/services/platform-notes.service";
import type { NoteSeverity } from "@/types";

const SEVERITY_META: Record<
  NoteSeverity,
  { label: string; icon: React.ElementType; className: string }
> = {
  INFO: {
    label: "Informativo",
    icon: Info,
    className: "border-oliva/35 bg-oliva/10 text-oliva-oscuro",
  },
  WARNING: {
    label: "Advertencia",
    icon: AlertTriangle,
    className: "border-miel/45 bg-miel/15 text-tueste-oscuro",
  },
  CRITICAL: {
    label: "Crítico",
    icon: Siren,
    className: "border-rojo-error/35 bg-rojo-error/10 text-rojo-error",
  },
};

export function AdminPlatformNotesView() {
  const [form, setForm] = useState<CreatePlatformNotePayload>({
    title: "",
    content: "",
    severity: "INFO",
  });
  const [saving, setSaving] = useState(false);
  const { data: notes, loading, error, refetch } = useAsyncData(
    () => platformNotesApi.list(),
    []
  );

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSaving(true);
    try {
      await platformNotesApi.create(form);
      setForm({ title: "", content: "", severity: "INFO" });
      toast.success("Anotación registrada");
      refetch();
    } catch (err) {
      toast.error(err instanceof Error ? err.message : "No se pudo registrar la anotación");
    } finally {
      setSaving(false);
    }
  }

  return (
    <section>
      <p className="font-mono text-[11px] uppercase tracking-wider text-tueste">
        Estado de plataforma
      </p>
      <h1 className="mt-1 font-display text-3xl font-medium tracking-tight text-espresso">
        Bitácora administrativa
      </h1>

      <div className="mt-7 grid gap-5 lg:grid-cols-[0.9fr_1.1fr]">
        <form
          onSubmit={handleSubmit}
          className="glass-panel rounded-md border border-white/50 p-5"
        >
          <div className="flex items-center gap-2 text-sm font-semibold text-espresso">
            <ClipboardList className="h-4 w-4 text-tueste" />
            Nueva anotación
          </div>

          <div className="mt-5 space-y-4">
            <Input
              label="Título"
              value={form.title}
              onChange={(event) =>
                setForm((current) => ({ ...current, title: event.target.value }))
              }
              placeholder="Ej. Revisión de pagos"
              required
            />

            <div className="flex flex-col gap-1.5">
              <label className="font-mono text-[11px] uppercase tracking-wider text-espresso/60">
                Prioridad
              </label>
              <div className="grid grid-cols-3 gap-2">
                {(["INFO", "WARNING", "CRITICAL"] as NoteSeverity[]).map((severity) => {
                  const meta = SEVERITY_META[severity];
                  const Icon = meta.icon;
                  const active = form.severity === severity;
                  return (
                    <button
                      key={severity}
                      type="button"
                      onClick={() => setForm((current) => ({ ...current, severity }))}
                      className={`flex h-10 items-center justify-center gap-1.5 rounded-sm border px-2 font-mono text-[10px] uppercase tracking-wide transition-colors ${
                        active
                          ? meta.className
                          : "border-linea bg-pergamino/70 text-espresso/50 hover:border-tueste"
                      }`}
                    >
                      <Icon className="h-3.5 w-3.5" />
                      {meta.label}
                    </button>
                  );
                })}
              </div>
            </div>

            <Textarea
              label="Reporte"
              value={form.content}
              onChange={(event) =>
                setForm((current) => ({ ...current, content: event.target.value }))
              }
              placeholder="Describe el estado, incidencia o decisión tomada..."
              required
              className="min-h-36"
            />

            <Button type="submit" loading={saving} fullWidth>
              Registrar anotación
            </Button>
          </div>
        </form>

        <div className="glass-panel rounded-md border border-white/50 p-5">
          <p className="font-mono text-[11px] uppercase tracking-wider text-espresso/50">
            Historial
          </p>

          {loading && <LoadingState label="Cargando bitácora..." />}
          {error && <ErrorState message={error} onRetry={refetch} />}

          {!loading && !error && (
            <div className="mt-4 space-y-3">
              {(notes ?? []).length === 0 && (
                <p className="rounded-sm border border-linea bg-pergamino/65 px-4 py-8 text-center text-sm text-espresso/50">
                  Todavía no hay anotaciones registradas.
                </p>
              )}

              {(notes ?? []).map((note) => {
                const meta = SEVERITY_META[note.severity];
                const Icon = meta.icon;
                return (
                  <article
                    key={note.id}
                    className="rounded-sm border border-white/45 bg-pergamino/70 p-4"
                  >
                    <div className="flex flex-wrap items-start justify-between gap-3">
                      <div>
                        <p className="text-sm font-semibold text-espresso">{note.title}</p>
                        <p className="mt-1 font-mono text-[11px] text-espresso/45">
                          {formatDate(note.createdAt)} ·{" "}
                          {note.author?.name || note.author?.email || "Admin"}
                        </p>
                      </div>
                      <span
                        className={`inline-flex items-center gap-1.5 rounded-sm border px-2 py-1 font-mono text-[10px] uppercase tracking-wide ${meta.className}`}
                      >
                        <Icon className="h-3.5 w-3.5" />
                        {meta.label}
                      </span>
                    </div>
                    <p className="mt-3 whitespace-pre-wrap text-sm leading-6 text-espresso/70">
                      {note.content}
                    </p>
                  </article>
                );
              })}
            </div>
          )}
        </div>
      </div>
    </section>
  );
}
