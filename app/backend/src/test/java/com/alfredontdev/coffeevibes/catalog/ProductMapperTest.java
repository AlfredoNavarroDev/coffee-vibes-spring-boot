package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.mapper.ProductMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class ProductMapperTest {

    @Test
    void omitsInactiveModifiers() {
        Product latte = product(category("Café", "cafe"), "Latte", "bebida", "4.50");
        ProductModifier oat = new ProductModifier(latte, "Avena", BigDecimal.ONE);
        oat.setId(1);
        ProductModifier gone = new ProductModifier(latte, "Retirado", BigDecimal.ONE);
        gone.setId(2);
        gone.setIsActive(false);
        latte.getModifiers().add(oat);
        latte.getModifiers().add(gone);

        assertThat(new ProductMapper().toResponse(latte).modifiers())
                .extracting(m -> m.name())
                .containsExactly("Avena");
    }
}
