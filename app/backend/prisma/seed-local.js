// Script para hacer seed contra la DB externa de Render
// Usa pg directamente en vez de Prisma adapter

const { Client } = require("pg");
const bcrypt = require("bcrypt");

const DATABASE_URL = process.env.DATABASE_URL;

async function main() {
  console.log("Conectando a la DB...");
  const client = new Client({ connectionString: DATABASE_URL });
  await client.connect();
  console.log("Conectado.");

  const hash = await bcrypt.hash("test123", 10);
  const ownerHash = await bcrypt.hash("owner123", 10);
  const adminHash = await bcrypt.hash("admin123", 10);

  // Insertar usuarios si no existen
  const users = [
    { email: "cliente@test.com", name: "Cliente Test", password: hash, role: "CUSTOMER" },
    { email: "owner@coffeevibes.com", name: "Dueno Coffee Vibes", password: ownerHash, role: "OWNER" },
    { email: "admin@coffeevibes.com", name: "Admin Coffee Vibes", password: adminHash, role: "ADMIN" },
  ];

  for (const u of users) {
    await client.query(
      `INSERT INTO "User" (email, name, password, role, "createdAt", "updatedAt")
       VALUES ($1, $2, $3, $4, NOW(), NOW())
       ON CONFLICT (email) DO NOTHING`,
      [u.email, u.name, u.password, u.role]
    );
    console.log(`  ✓ ${u.email}`);
  }

  // Insertar categorías
  const categories = [
    { name: "Granos", slug: "granos" },
    { name: "Cafe Molido", slug: "cafe-molido" },
    { name: "Bebidas", slug: "bebidas" },
    { name: "Accesorios", slug: "accesorios" },
  ];

  for (const c of categories) {
    await client.query(
      `INSERT INTO "Category" (name, slug) VALUES ($1, $2) ON CONFLICT (slug) DO NOTHING`,
      [c.name, c.slug]
    );
    console.log(`  ✓ Categoría: ${c.name}`);
  }

  await client.end();
  console.log("Seed completado.");
}

main().catch((err) => {
  console.error("Error:", err.message);
  process.exit(1);
});