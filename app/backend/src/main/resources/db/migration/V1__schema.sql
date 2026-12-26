CREATE TYPE "Role" AS ENUM ('CUSTOMER', 'ADMIN');
CREATE TYPE "Size" AS ENUM ('SMALL', 'MEDIUM', 'LARGE');
CREATE TYPE "DeliveryType" AS ENUM ('DELIVERY', 'LOCAL');
CREATE TYPE "OrderStatus" AS ENUM ('PENDING', 'PAID', 'PREPARING', 'READY', 'DELIVERED', 'CANCELLED');
CREATE TYPE "PaymentStatus" AS ENUM ('PENDING', 'APPROVED', 'REJECTED', 'REFUNDED');

CREATE TABLE "User" (
    "id"        SERIAL PRIMARY KEY,
    "email"     TEXT NOT NULL CONSTRAINT "User_email_check" CHECK ("email" ~ '\S'),
    "name"      TEXT,
    "password"  TEXT,
    "role"      "Role" NOT NULL DEFAULT 'CUSTOMER',
    "googleId"  TEXT CONSTRAINT "User_googleId_key" UNIQUE,
    "phone"     TEXT,
    "createdAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    "updatedAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX "User_email_lower_key" ON "User" (lower("email"));

CREATE TABLE "Address" (
    "id"        SERIAL PRIMARY KEY,
    "userId"    INTEGER NOT NULL REFERENCES "User" ("id"),
    "street"    TEXT NOT NULL CONSTRAINT "Address_street_check" CHECK ("street" ~ '\S'),
    "city"      TEXT NOT NULL CONSTRAINT "Address_city_check" CHECK ("city" ~ '\S'),
    "reference" TEXT,
    "isDefault" BOOLEAN NOT NULL DEFAULT false,
    "createdAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    -- target of the composite foreign key on "Order"
    CONSTRAINT "Address_id_userId_key" UNIQUE ("id", "userId")
);
CREATE INDEX "Address_userId_idx" ON "Address" ("userId");
CREATE UNIQUE INDEX "Address_one_default_per_user_key" ON "Address" ("userId") WHERE "isDefault";

CREATE TABLE "Category" (
    "id"        SERIAL PRIMARY KEY,
    "name"      TEXT NOT NULL CONSTRAINT "Category_name_key" UNIQUE
                CONSTRAINT "Category_name_check" CHECK ("name" ~ '\S'),
    "slug"      TEXT NOT NULL CONSTRAINT "Category_slug_key" UNIQUE
                CONSTRAINT "Category_slug_check" CHECK ("slug" ~ '\S'),
    "createdAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);

CREATE TABLE "ProductType" (
    "code" TEXT PRIMARY KEY
);
INSERT INTO "ProductType" ("code") VALUES ('grano'), ('molido'), ('bebida'), ('accesorio');

CREATE TABLE "Product" (
    "id"          SERIAL PRIMARY KEY,
    "name"        TEXT NOT NULL CONSTRAINT "Product_name_check" CHECK ("name" ~ '\S'),
    "description" TEXT,
    "imageUrl"    TEXT,
    "categoryId"  INTEGER NOT NULL REFERENCES "Category" ("id"),
    "productType" TEXT NOT NULL REFERENCES "ProductType" ("code"),
    "hasSizes"    BOOLEAN NOT NULL DEFAULT false,
    "basePrice"   DECIMAL(10,2) NOT NULL CONSTRAINT "Product_basePrice_check" CHECK ("basePrice" >= 0),
    "stock"       INTEGER NOT NULL DEFAULT 0 CONSTRAINT "Product_stock_check" CHECK ("stock" >= 0),
    "isActive"    BOOLEAN NOT NULL DEFAULT true,
    "createdAt"   TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    "updatedAt"   TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);
CREATE INDEX "Product_categoryId_idx" ON "Product" ("categoryId");
CREATE INDEX "Product_productType_idx" ON "Product" ("productType");

CREATE TABLE "ProductSize" (
    "id"        SERIAL PRIMARY KEY,
    "productId" INTEGER NOT NULL REFERENCES "Product" ("id"),
    "size"      "Size" NOT NULL,
    "price"     DECIMAL(10,2) NOT NULL CONSTRAINT "ProductSize_price_check" CHECK ("price" >= 0),
    "createdAt" TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    CONSTRAINT "ProductSize_productId_size_key" UNIQUE ("productId", "size")
);

CREATE TABLE "ProductModifier" (
    "id"         SERIAL PRIMARY KEY,
    "productId"  INTEGER NOT NULL REFERENCES "Product" ("id"),
    "name"       TEXT NOT NULL CONSTRAINT "ProductModifier_name_check" CHECK ("name" ~ '\S'),
    "extraPrice" DECIMAL(10,2) NOT NULL DEFAULT 0
                 CONSTRAINT "ProductModifier_extraPrice_check" CHECK ("extraPrice" >= 0),
    "isActive"   BOOLEAN NOT NULL DEFAULT true,
    "createdAt"  TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    CONSTRAINT "ProductModifier_productId_name_key" UNIQUE ("productId", "name")
);

CREATE TABLE "Order" (
    "id"                SERIAL PRIMARY KEY,
    "userId"            INTEGER NOT NULL REFERENCES "User" ("id"),
    "addressId"         INTEGER,
    "deliveryType"      "DeliveryType" NOT NULL,
    "deliveryStreet"    TEXT,
    "deliveryCity"      TEXT,
    "deliveryReference" TEXT,
    "status"            "OrderStatus" NOT NULL DEFAULT 'PENDING',
    "subtotal"          DECIMAL(10,2) NOT NULL CONSTRAINT "Order_subtotal_check" CHECK ("subtotal" >= 0),
    "deliveryFee"       DECIMAL(10,2) NOT NULL DEFAULT 0
                        CONSTRAINT "Order_deliveryFee_check" CHECK ("deliveryFee" >= 0),
    "total"             DECIMAL(10,2) NOT NULL,
    "notes"             TEXT,
    "createdAt"         TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    "updatedAt"         TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    CONSTRAINT "Order_total_check" CHECK ("total" = "subtotal" + "deliveryFee"),
    CONSTRAINT "Order_delivery_address_check" CHECK (
        ("deliveryType" = 'DELIVERY'
            AND "deliveryStreet" IS NOT NULL AND "deliveryStreet" ~ '\S'
            AND "deliveryCity" IS NOT NULL AND "deliveryCity" ~ '\S')
        OR ("deliveryType" = 'LOCAL'
            AND "addressId" IS NULL AND "deliveryStreet" IS NULL
            AND "deliveryCity" IS NULL AND "deliveryReference" IS NULL)),
    -- the address must belong to the buyer; only "addressId" is cleared when it is deleted
    CONSTRAINT "Order_address_owner_fkey" FOREIGN KEY ("addressId", "userId")
        REFERENCES "Address" ("id", "userId") ON DELETE SET NULL ("addressId")
);
CREATE INDEX "Order_userId_idx" ON "Order" ("userId");
CREATE INDEX "Order_addressId_idx" ON "Order" ("addressId");

CREATE TABLE "OrderItem" (
    "id"            SERIAL PRIMARY KEY,
    "orderId"       INTEGER NOT NULL REFERENCES "Order" ("id"),
    "productId"     INTEGER NOT NULL REFERENCES "Product" ("id"),
    "productSizeId" INTEGER REFERENCES "ProductSize" ("id") ON DELETE SET NULL,
    "productName"   TEXT NOT NULL CONSTRAINT "OrderItem_productName_check" CHECK ("productName" ~ '\S'),
    "size"          "Size",
    "quantity"      INTEGER NOT NULL CONSTRAINT "OrderItem_quantity_check" CHECK ("quantity" > 0),
    "unitPrice"     DECIMAL(10,2) NOT NULL CONSTRAINT "OrderItem_unitPrice_check" CHECK ("unitPrice" >= 0),
    "totalPrice"    DECIMAL(10,2) NOT NULL CONSTRAINT "OrderItem_totalPrice_check" CHECK ("totalPrice" >= 0),
    "createdAt"     TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    CONSTRAINT "OrderItem_size_copy_check" CHECK ("productSizeId" IS NULL OR "size" IS NOT NULL)
);
CREATE INDEX "OrderItem_orderId_idx" ON "OrderItem" ("orderId");
CREATE INDEX "OrderItem_productId_idx" ON "OrderItem" ("productId");
CREATE INDEX "OrderItem_productSizeId_idx" ON "OrderItem" ("productSizeId");

CREATE TABLE "OrderItemModifier" (
    "id"           SERIAL PRIMARY KEY,
    "orderItemId"  INTEGER NOT NULL REFERENCES "OrderItem" ("id"),
    "modifierId"   INTEGER NOT NULL REFERENCES "ProductModifier" ("id"),
    "modifierName" TEXT NOT NULL CONSTRAINT "OrderItemModifier_modifierName_check" CHECK ("modifierName" ~ '\S'),
    "extraPrice"   DECIMAL(10,2) NOT NULL CONSTRAINT "OrderItemModifier_extraPrice_check" CHECK ("extraPrice" >= 0),
    "createdAt"    TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);
CREATE INDEX "OrderItemModifier_orderItemId_idx" ON "OrderItemModifier" ("orderItemId");
CREATE INDEX "OrderItemModifier_modifierId_idx" ON "OrderItemModifier" ("modifierId");

CREATE TABLE "Payment" (
    "id"             SERIAL PRIMARY KEY,
    "orderId"        INTEGER NOT NULL REFERENCES "Order" ("id"),
    "mpPaymentId"    TEXT CONSTRAINT "Payment_mpPaymentId_key" UNIQUE,
    "mpPreferenceId" TEXT,
    "status"         "PaymentStatus" NOT NULL DEFAULT 'PENDING',
    "amount"         DECIMAL(10,2) NOT NULL CONSTRAINT "Payment_amount_check" CHECK ("amount" >= 0),
    "createdAt"      TIMESTAMPTZ(3) NOT NULL DEFAULT now(),
    "updatedAt"      TIMESTAMPTZ(3) NOT NULL DEFAULT now()
);
CREATE INDEX "Payment_orderId_idx" ON "Payment" ("orderId");
