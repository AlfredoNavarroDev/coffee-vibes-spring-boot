import Link from "next/link";
import { Coffee } from "lucide-react";
import { OriginSeal } from "@/components/ui/origin-seal";

export default function AuthLayout({ children }: { children: React.ReactNode }) {
  return (
    <div className="grid min-h-screen bg-crudo md:grid-cols-[0.92fr_1.08fr]">
      <div className="relative flex flex-col overflow-hidden px-6 py-5 sm:px-10 md:py-6">
        <div className="pointer-events-none absolute -left-28 bottom-0 h-72 w-72 rounded-full bg-miel/10 blur-3xl" />
        <div className="pointer-events-none absolute -right-32 top-20 h-80 w-80 rounded-full bg-tueste/10 blur-3xl" />

        <Link
          href="/"
          className="relative z-10 flex items-center gap-2.5 text-espresso transition-colors hover:text-tueste-oscuro"
        >
          <Coffee className="h-6 w-6" />
          <span className="font-display text-lg font-semibold tracking-tight">
            Coffee Vibes
          </span>
        </Link>

        <div className="relative z-10 flex flex-1 items-center justify-center py-5">
          <div className="w-full max-w-md">{children}</div>
        </div>
      </div>

      <div className="relative hidden items-center justify-center overflow-hidden border-l border-linea bg-grain md:flex">
        <div className="absolute h-[70%] w-[70%] rounded-full bg-pergamino-2" />
        <OriginSeal size={250} className="relative" />
        <p className="absolute bottom-8 left-10 right-10 font-display text-lg italic text-tueste-oscuro/70">
          &ldquo;Cada lote, trazado desde la chacra hasta tu taza.&rdquo;
        </p>
      </div>
    </div>
  );
}
