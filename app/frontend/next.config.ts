import type { NextConfig } from "next";

// Sin images.remotePatterns: las fotos del catálogo usan `unoptimized`, así que el navegador las pide
// directamente y el optimizador no acepta imágenes de otros dominios.
const nextConfig: NextConfig = {
  output: "standalone",
};

export default nextConfig;
