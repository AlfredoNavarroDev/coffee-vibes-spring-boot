package com.alfredontdev.coffeevibes.catalog;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import java.math.BigDecimal;

public final class CatalogFixtures {

    private CatalogFixtures() {}

    public static Category category(String name, String slug) {
        return new Category(name, slug);
    }

    /** Unsaved, active product with no sizes or modifiers. */
    public static Product product(Category category, String name, String productType, String basePrice) {
        Product p = new Product();
        p.setName(name);
        p.setCategory(category);
        p.setProductType(productType);
        p.setHasSizes(false);
        p.setBasePrice(new BigDecimal(basePrice));
        p.setStock(0);
        p.setIsActive(true);
        return p;
    }
}
