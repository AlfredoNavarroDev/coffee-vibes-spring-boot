const { PrismaClient } = require("@prisma/client");
const { PrismaPg } = require("@prisma/adapter-pg");
const bcrypt = require("bcrypt");
require("dotenv").config({ path: require("path").join(__dirname, "..", ".env") });

const connectionString = process.env.DATABASE_URL;
const adapter = new PrismaPg({ connectionString });
const prisma = new PrismaClient({ adapter });




async function main() {
  console.log("Seeding database...");

  const hashedPassword = await bcrypt.hash("admin123", 10);

  const admin = await prisma.user.upsert({
    where: { email: "admin@coffeevibes.com" },
    update: {},
    create: {
      email: "admin@coffeevibes.com",
      name: "Admin",
      password: hashedPassword,
      role: "ADMIN",
    },
  });

  const ownerPassword = await bcrypt.hash("owner123", 10);

  const owner = await prisma.user.upsert({
    where: { email: "owner@coffeevibes.com" },
    update: {},
    create: {
      email: "owner@coffeevibes.com",
      name: "Dueno Coffee Vibes",
      password: ownerPassword,
      role: "OWNER",
    },
  });

  const customerPassword = await bcrypt.hash("test123", 10);

  const customer = await prisma.user.upsert({
    where: { email: "cliente@test.com" },
    update: {},
    create: {
      email: "cliente@test.com",
      name: "Cliente Test",
      password: customerPassword,
      role: "CUSTOMER",
    },
  });

  const secondCustomer = await prisma.user.upsert({
    where: { email: "ana@test.com" },
    update: {},
    create: {
      email: "ana@test.com",
      name: "Ana Ramos",
      password: customerPassword,
      role: "CUSTOMER",
      phone: "999888777",
    },
  });

  const categoriesData = [
    { name: "Cafe en Grano", slug: "cafe-en-grano" },
    { name: "Cafe Molido", slug: "cafe-molido" },
    { name: "Bebidas Calientes", slug: "bebidas-calientes" },
    { name: "Bebidas Frias", slug: "bebidas-frias" },
    { name: "Accesorios", slug: "accesorios" },
  ];

  const categories = {};
  for (const cat of categoriesData) {
    const category = await prisma.category.upsert({
      where: { slug: cat.slug },
      update: {},
      create: cat,
    });
    categories[cat.slug] = category;
  }

  const productsData = [
    {
      name: "Cafe Arábica Peruano",
      description: "Cafe de especialidad cultivado en las alturas de Chanchamayo",
      imageUrl: "https://images.unsplash.com/photo-1559056199-641a0ac8b55e",
      categorySlug: "cafe-en-grano",
      productType: "grano",
      basePrice: 25.0,
      stock: 50,
      hasSizes: false,
    },
    {
      name: "Cafe Colombiano Supremo",
      description: "Cafe colombiano de exportacion, sabor suave y aroma intenso",
      imageUrl: "https://images.unsplash.com/photo-1587734195503-904fca47e0e9",
      categorySlug: "cafe-en-grano",
      productType: "grano",
      basePrice: 28.0,
      stock: 40,
      hasSizes: false,
    },
    {
      name: "Cafe Molido Clasico",
      description: "Cafe molido para preparacion en filtro o prensa francesa",
      imageUrl: "https://images.unsplash.com/photo-1514432324607-a09d9b4aefda",
      categorySlug: "cafe-molido",
      productType: "molido",
      basePrice: 22.0,
      stock: 60,
      hasSizes: false,
    },
    {
      name: "Cafe Molido Descafeinado",
      description: "Cafe molido descafeinado, mismo sabor sin la cafeina",
      imageUrl: "https://images.unsplash.com/photo-1509042239860-f550ce710b93",
      categorySlug: "cafe-molido",
      productType: "molido",
      basePrice: 24.0,
      stock: 30,
      hasSizes: false,
    },
    {
      name: "Espresso",
      description: "Cafe espresso clasico",
      imageUrl: "https://images.unsplash.com/photo-1510707577719-ae7c14805e3a",
      categorySlug: "bebidas-calientes",
      productType: "bebida",
      basePrice: 8.0,
      stock: 100,
      hasSizes: true,
    },
    {
      name: "Cafe Latte",
      description: "Cafe latte con leche vaporizada",
      imageUrl: "https://images.unsplash.com/photo-1572442388796-11668a67e53d",
      categorySlug: "bebidas-calientes",
      productType: "bebida",
      basePrice: 10.0,
      stock: 80,
      hasSizes: true,
    },
    {
      name: "Cold Brew",
      description: "Cafe de extraccion en frio, suave y refrescante",
      imageUrl: "https://images.unsplash.com/photo-1461023058943-07fcbe16d735",
      categorySlug: "bebidas-frias",
      productType: "bebida",
      basePrice: 12.0,
      stock: 60,
      hasSizes: true,
    },
    {
      name: "Frappe de Cafe",
      description: "Cafe frappe con hielo y crema",
      imageUrl: "https://images.unsplash.com/photo-1525803377221-718e83daef4f",
      categorySlug: "bebidas-frias",
      productType: "bebida",
      basePrice: 14.0,
      stock: 50,
      hasSizes: false,
    },
    {
      name: "Taza Ceramica Coffee Vibes",
      description: "Taza de ceramica con logo de Coffee Vibes",
      imageUrl: "https://images.unsplash.com/photo-1514228742587-6b1558fcca3d",
      categorySlug: "accesorios",
      productType: "accesorio",
      basePrice: 18.0,
      stock: 30,
      hasSizes: false,
    },
    {
      name: "Prensa Francesa",
      description: "Prensa francesa de vidrio para preparar cafe",
      imageUrl: "https://images.unsplash.com/photo-1568640347023-a616a30bc3bd",
      categorySlug: "accesorios",
      productType: "accesorio",
      basePrice: 45.0,
      stock: 20,
      hasSizes: false,
    },
  ];

  for (const prod of productsData) {
    const existingProduct = await prisma.product.findFirst({
      where: { name: prod.name },
    });

    if (!existingProduct) {
      const product = await prisma.product.create({
        data: {
          name: prod.name,
          description: prod.description,
          imageUrl: prod.imageUrl,
          categoryId: categories[prod.categorySlug].id,
          productType: prod.productType,
          basePrice: prod.basePrice,
          stock: prod.stock,
          hasSizes: prod.hasSizes,
        },
      });

      if (prod.hasSizes) {
        await prisma.productSize.createMany({
          data: [
            { productId: product.id, size: "SMALL", price: prod.basePrice },
            { productId: product.id, size: "MEDIUM", price: prod.basePrice + 2.0 },
            { productId: product.id, size: "LARGE", price: prod.basePrice + 4.0 },
          ],
        });
      }

      if (prod.productType === "bebida") {
        await prisma.productModifier.createMany({
          data: [
            { productId: product.id, name: "Shot extra de espresso", extraPrice: 2.0 },
            { productId: product.id, name: "Leche de almendras", extraPrice: 1.5 },
            { productId: product.id, name: "Crema batida", extraPrice: 1.0 },
          ],
        });
      }
    }
  }

  async function ensureAddress(user, data) {
    const existing = await prisma.address.findFirst({
      where: { userId: user.id, street: data.street, city: data.city },
    });

    if (existing) return existing;

    return prisma.address.create({
      data: {
        userId: user.id,
        street: data.street,
        city: data.city,
        reference: data.reference,
        isDefault: data.isDefault || false,
      },
    });
  }

  const customerAddress = await ensureAddress(customer, {
    street: "Av. Los Aromas 123",
    city: "Lima",
    reference: "Frente al parque central",
    isDefault: true,
  });

  const secondCustomerAddress = await ensureAddress(secondCustomer, {
    street: "Jr. Cafetales 456",
    city: "Lima",
    reference: "Piso 3",
    isDefault: true,
  });

  const products = await prisma.product.findMany({
    include: { sizes: true, modifiers: true },
    orderBy: { id: "asc" },
  });

  const productByName = new Map(products.map((product) => [product.name, product]));

  async function createSeedOrder({ user, address, status, deliveryType, notes, lines, createdAt }) {
    const existing = await prisma.order.findFirst({
      where: { userId: user.id, notes },
    });

    if (existing) return existing;

    let subtotal = 0;
    const items = [];

    for (const line of lines) {
      const product = productByName.get(line.productName);
      if (!product) {
        throw new Error(`Producto requerido para seed no encontrado: ${line.productName}`);
      }

      const productSize = line.size
        ? product.sizes.find((size) => size.size === line.size)
        : null;

      const unitPrice = productSize ? Number(productSize.price) : Number(product.basePrice);
      const selectedModifiers = (line.modifierNames || []).map((name) => {
        const modifier = product.modifiers.find((m) => m.name === name);
        if (!modifier) {
          throw new Error(`Modificador requerido para seed no encontrado: ${name}`);
        }
        return modifier;
      });

      const modifiersTotal = selectedModifiers.reduce(
        (sum, modifier) => sum + Number(modifier.extraPrice),
        0
      );
      const totalPrice = (unitPrice + modifiersTotal) * line.quantity;
      subtotal += totalPrice;

      const itemData = {
        productId: product.id,
        productSizeId: productSize ? productSize.id : null,
        quantity: line.quantity,
        unitPrice,
        totalPrice,
      };

      if (selectedModifiers.length > 0) {
        itemData.modifiers = {
          create: selectedModifiers.map((modifier) => ({
            modifierId: modifier.id,
            extraPrice: modifier.extraPrice,
          })),
        };
      }

      items.push(itemData);
    }

    const deliveryFee = deliveryType === "DELIVERY" ? 5.0 : 0;
    const total = subtotal + deliveryFee;

    return prisma.order.create({
      data: {
        userId: user.id,
        addressId: deliveryType === "DELIVERY" ? address.id : null,
        deliveryType,
        status,
        subtotal,
        deliveryFee,
        total,
        notes,
        createdAt,
        updatedAt: createdAt,
        items: { create: items },
        payment: ["PAID", "PREPARING", "READY", "DELIVERED"].includes(status)
          ? {
              create: {
                status: "APPROVED",
                amount: total,
                mpPaymentId: `seed-${user.id}-${createdAt.getTime()}`,
                mpPreferenceId: `pref-seed-${user.id}-${createdAt.getTime()}`,
                createdAt,
                updatedAt: createdAt,
              },
            }
          : undefined,
      },
    });
  }

  await createSeedOrder({
    user: customer,
    address: customerAddress,
    status: "DELIVERED",
    deliveryType: "DELIVERY",
    notes: "Seed: pedido entregado con café en grano y latte",
    createdAt: new Date("2026-06-27T15:30:00.000Z"),
    lines: [
      { productName: "Cafe Arábica Peruano", quantity: 1 },
      {
        productName: "Cafe Latte",
        quantity: 2,
        size: "MEDIUM",
        modifierNames: ["Shot extra de espresso"],
      },
    ],
  });

  await createSeedOrder({
    user: customer,
    address: customerAddress,
    status: "PREPARING",
    deliveryType: "LOCAL",
    notes: "Seed: recojo en tienda con cold brew",
    createdAt: new Date("2026-07-01T18:10:00.000Z"),
    lines: [
      {
        productName: "Cold Brew",
        quantity: 2,
        size: "LARGE",
        modifierNames: ["Crema batida"],
      },
    ],
  });

  await createSeedOrder({
    user: secondCustomer,
    address: secondCustomerAddress,
    status: "PENDING",
    deliveryType: "DELIVERY",
    notes: "Seed: pedido pendiente de pago",
    createdAt: new Date("2026-07-03T14:45:00.000Z"),
    lines: [
      { productName: "Prensa Francesa", quantity: 1 },
      { productName: "Cafe Molido Clasico", quantity: 2 },
    ],
  });

  console.log("Seed completed successfully");
  console.log("  Admin: admin@coffeevibes.com / admin123");
  console.log("  Owner: owner@coffeevibes.com / owner123");
  console.log("  Customer: cliente@test.com / test123");
  console.log("  Customer: ana@test.com / test123");
}

main()
  .catch((e) => {
    console.error(e);
    process.exit(1);
  })
  .finally(async () => {
    await prisma.$disconnect();
  });
