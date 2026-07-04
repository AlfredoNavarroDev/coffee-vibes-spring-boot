import type { MetadataRoute } from "next";

export default function robots(): MetadataRoute.Robots {
  const siteUrl = process.env.NEXT_PUBLIC_SITE_URL || "http://localhost:3001";

  return {
    rules: [
      {
        userAgent: "*",
        allow: ["/", "/tienda", "/tienda/"],
        disallow: ["/admin", "/carrito", "/checkout", "/perfil", "/pedidos"],
      },
    ],
    sitemap: `${siteUrl}/sitemap.xml`,
  };
}
