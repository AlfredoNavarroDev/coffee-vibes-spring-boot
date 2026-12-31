"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { usePathname, useRouter } from "next/navigation";
import { Coffee, LogOut, Menu, ShoppingBag, User2, X, LayoutDashboard } from "lucide-react";
import { useAuthStore, isStaff } from "@/store/auth.store";
import { useCartStore } from "@/store/cart.store";
import { cn } from "@/lib/utils";

const NAV_LINKS = [
  { href: "/", label: "Inicio" },
  { href: "/tienda", label: "Tienda" },
  { href: "/pedidos", label: "Mis pedidos" },
];

export function StoreHeader() {
  const pathname = usePathname();
  const router = useRouter();
  const user = useAuthStore((s) => s.user);
  const logout = useAuthStore((s) => s.logout);
  // Desde `s.lines`, no con un método que use get(): al hidratar daría el carrito guardado, distinto del HTML inicial
  const totalItems = useCartStore((s) => s.lines.reduce((sum, l) => sum + l.quantity, 0));
  const [menuOpen, setMenuOpen] = useState(false);
  const [scrolled, setScrolled] = useState(false);
  const isHome = pathname === "/";
  const isHeroTop = isHome && !scrolled;

  useEffect(() => {
    if (!isHome) return;

    function handleScroll() {
      setScrolled(window.scrollY > 24);
    }

    const frame = window.requestAnimationFrame(handleScroll);
    window.addEventListener("scroll", handleScroll, { passive: true });
    return () => {
      window.cancelAnimationFrame(frame);
      window.removeEventListener("scroll", handleScroll);
    };
  }, [isHome]);

  function handleLogout() {
    logout();
    setMenuOpen(false);
    router.push("/");
  }

  return (
    <header
      className={cn(
        "top-0 z-40 transition-colors duration-300",
        isHome
          ? cn(
              "fixed left-0 right-0",
              scrolled
                ? "bg-white/18 shadow-[0_18px_55px_rgba(43,27,20,0.12),inset_0_1px_0_rgba(255,255,255,0.45)] backdrop-blur-2xl"
                : "bg-transparent"
            )
          : "sticky border-b border-linea bg-crudo/95 backdrop-blur-sm"
      )}
    >
      {!isHome && <div className="dash-line absolute bottom-0 left-0 right-0" />}
      <div className="mx-auto flex h-16 max-w-6xl items-center justify-between px-4 sm:px-6">
        <Link
          href="/"
          className={cn(
            "flex shrink-0 items-center gap-2.5 transition-colors",
            isHeroTop
              ? "text-white hover:text-tueste-oscuro lg:-translate-x-[68px]"
              : cn("text-espresso hover:text-tueste-oscuro", isHome && "lg:-translate-x-[68px]")
          )}
        >
          <Coffee className="h-6 w-6" strokeWidth={2} />
          <span className="font-display text-lg font-semibold tracking-tight">
            Coffee Vibes
          </span>
        </Link>

        <nav className="hidden items-center gap-7 md:flex">
          {NAV_LINKS.map((link) => (
            <Link
              key={link.href}
              href={link.href}
              className={cn(
                "font-mono text-[12px] uppercase tracking-wider transition-colors",
                isHeroTop
                  ? "text-white/85 hover:text-tueste-oscuro"
                  : "text-espresso/60 hover:text-tueste-oscuro",
                pathname === link.href && (isHeroTop ? "text-white" : "text-tueste-oscuro")
              )}
            >
              {link.label}
            </Link>
          ))}
          {user && isStaff(user.role) && (
            <Link
              href="/admin"
              className={cn(
                "flex items-center gap-1.5 font-mono text-[12px] uppercase tracking-wider transition-colors",
                isHeroTop
                  ? "text-white/85 hover:text-tueste-oscuro"
                  : "text-oliva-oscuro hover:text-oliva",
                pathname.startsWith("/admin") && (isHeroTop ? "text-white" : "text-oliva")
              )}
            >
              <LayoutDashboard className="h-3.5 w-3.5" />
              Panel
            </Link>
          )}
        </nav>

        <div className={cn("flex items-center gap-3", isHome && "lg:translate-x-[96px]")}>
          <Link
            href="/carrito"
            className={cn(
              "relative flex h-10 w-10 items-center justify-center transition-colors",
              isHeroTop ? "text-white hover:text-tueste-oscuro" : "text-espresso hover:text-tueste-oscuro"
            )}
            aria-label="Ver carrito"
          >
            <ShoppingBag className="h-[18px] w-[18px]" />
            {totalItems > 0 && (
              <span className="absolute -right-1.5 -top-1.5 flex h-5 min-w-5 items-center justify-center rounded-full bg-tueste-oscuro px-1 font-mono text-[10px] font-semibold text-pergamino">
                {totalItems}
              </span>
            )}
          </Link>

          {user ? (
            <div className="hidden items-center gap-2 sm:flex">
              <Link
                href="/perfil"
                className={cn(
                  "flex h-10 items-center gap-2 text-sm transition-colors",
                  isHeroTop ? "text-white hover:text-tueste-oscuro" : "text-espresso hover:text-tueste-oscuro"
                )}
              >
                <User2 className="h-4 w-4" />
                <span className="max-w-[110px] truncate">{user.name || user.email}</span>
              </Link>
              <button
                onClick={handleLogout}
                className={cn(
                  "flex h-10 w-10 items-center justify-center transition-colors",
                  isHeroTop ? "text-white/85 hover:text-tueste-oscuro" : "text-espresso/70 hover:text-rojo-error"
                )}
                aria-label="Cerrar sesión"
              >
                <LogOut className="h-4 w-4" />
              </button>
            </div>
          ) : (
            <Link
              href="/login"
              className={cn(
                "hidden h-10 w-10 items-center justify-center transition-colors sm:flex",
                isHeroTop ? "text-white hover:text-tueste-oscuro" : "text-espresso hover:text-tueste-oscuro"
              )}
              aria-label="Ingresar"
            >
              <User2 className="h-5 w-5" />
            </Link>
          )}

          <button
            className={cn(
              "flex h-10 w-10 items-center justify-center transition-colors md:hidden",
              isHeroTop ? "text-white hover:text-tueste-oscuro" : "text-espresso hover:text-tueste-oscuro"
            )}
            onClick={() => setMenuOpen((v) => !v)}
            aria-label="Abrir menú"
          >
            {menuOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
          </button>
        </div>
      </div>

      {menuOpen && (
        <div className="border-t border-linea bg-pergamino px-4 py-4 md:hidden">
          <nav className="flex flex-col gap-1">
            {NAV_LINKS.map((link) => (
              <Link
                key={link.href}
                href={link.href}
                onClick={() => setMenuOpen(false)}
                className="rounded-sm px-3 py-2.5 font-mono text-sm uppercase tracking-wide text-espresso/70 hover:bg-pergamino-2"
              >
                {link.label}
              </Link>
            ))}
            {user && isStaff(user.role) && (
              <Link
                href="/admin"
                onClick={() => setMenuOpen(false)}
                className="rounded-sm px-3 py-2.5 font-mono text-sm uppercase tracking-wide text-oliva-oscuro hover:bg-pergamino-2"
              >
                Panel de administración
              </Link>
            )}
            <div className="my-2 h-px bg-linea" />
            {user ? (
              <>
                <Link
                  href="/perfil"
                  onClick={() => setMenuOpen(false)}
                  className="rounded-sm px-3 py-2.5 text-sm text-espresso/70 hover:bg-pergamino-2"
                >
                  Mi perfil ({user.name || user.email})
                </Link>
                <button
                  onClick={handleLogout}
                  className="rounded-sm px-3 py-2.5 text-left text-sm text-rojo-error hover:bg-pergamino-2"
                >
                  Cerrar sesión
                </button>
              </>
            ) : (
              <Link
                href="/login"
                onClick={() => setMenuOpen(false)}
                className="rounded-sm bg-tueste-oscuro px-3 py-2.5 text-center text-sm font-medium text-pergamino"
              >
                Ingresar
              </Link>
            )}
          </nav>
        </div>
      )}
    </header>
  );
}
