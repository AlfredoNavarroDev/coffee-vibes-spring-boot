-- Sample catalog taken from the Express seed. No accounts, passwords, addresses or orders.
INSERT INTO "Category" ("name", "slug") VALUES
    ('Cafe en Grano', 'cafe-en-grano'),
    ('Cafe Molido', 'cafe-molido'),
    ('Bebidas Calientes', 'bebidas-calientes'),
    ('Bebidas Frias', 'bebidas-frias'),
    ('Accesorios', 'accesorios');

INSERT INTO "Product" ("name", "description", "imageUrl", "categoryId", "productType", "basePrice", "stock", "hasSizes")
SELECT v.name, v.description, v.image, c."id", v.type, v.price, v.stock, v.sizes
FROM (VALUES
    ('Cafe Arábica Peruano', 'Cafe de especialidad cultivado en las alturas de Chanchamayo',
     'https://images.unsplash.com/photo-1559056199-641a0ac8b55e', 'cafe-en-grano', 'grano', 25.00, 50, false),
    ('Cafe Colombiano Supremo', 'Cafe colombiano de exportacion, sabor suave y aroma intenso',
     'https://images.unsplash.com/photo-1587734195503-904fca47e0e9', 'cafe-en-grano', 'grano', 28.00, 40, false),
    ('Cafe Molido Clasico', 'Cafe molido para preparacion en filtro o prensa francesa',
     'https://images.unsplash.com/photo-1514432324607-a09d9b4aefda', 'cafe-molido', 'molido', 22.00, 60, false),
    ('Cafe Molido Descafeinado', 'Cafe molido descafeinado, mismo sabor sin la cafeina',
     'https://images.unsplash.com/photo-1509042239860-f550ce710b93', 'cafe-molido', 'molido', 24.00, 30, false),
    ('Espresso', 'Cafe espresso clasico',
     'https://images.unsplash.com/photo-1510707577719-ae7c14805e3a', 'bebidas-calientes', 'bebida', 8.00, 100, true),
    ('Cafe Latte', 'Cafe latte con leche vaporizada',
     'https://images.unsplash.com/photo-1572442388796-11668a67e53d', 'bebidas-calientes', 'bebida', 10.00, 80, true),
    ('Cold Brew', 'Cafe de extraccion en frio, suave y refrescante',
     'https://images.unsplash.com/photo-1461023058943-07fcbe16d735', 'bebidas-frias', 'bebida', 12.00, 60, true),
    ('Frappe de Cafe', 'Cafe frappe con hielo y crema',
     'https://images.unsplash.com/photo-1525803377221-718e83daef4f', 'bebidas-frias', 'bebida', 14.00, 50, false),
    ('Taza Ceramica Coffee Vibes', 'Taza de ceramica con logo de Coffee Vibes',
     'https://images.unsplash.com/photo-1514228742587-6b1558fcca3d', 'accesorios', 'accesorio', 18.00, 30, false),
    ('Prensa Francesa', 'Prensa francesa de vidrio para preparar cafe',
     'https://images.unsplash.com/photo-1568640347023-a616a30bc3bd', 'accesorios', 'accesorio', 45.00, 20, false)
) AS v(name, description, image, slug, type, price, stock, sizes)
JOIN "Category" c ON c."slug" = v.slug;

INSERT INTO "ProductSize" ("productId", "size", "price")
SELECT p."id", v.size::"Size", p."basePrice" + v.extra
FROM "Product" p
CROSS JOIN (VALUES ('SMALL', 0.00), ('MEDIUM', 2.00), ('LARGE', 4.00)) AS v(size, extra)
WHERE p."hasSizes";

INSERT INTO "ProductModifier" ("productId", "name", "extraPrice")
SELECT p."id", v.name, v.price
FROM "Product" p
CROSS JOIN (VALUES
    ('Shot extra de espresso', 2.00),
    ('Leche de almendras', 1.50),
    ('Crema batida', 1.00)
) AS v(name, price)
WHERE p."productType" = 'bebida';
