package com.alfredontdev.coffeevibes.catalog.mapper;

import com.alfredontdev.coffeevibes.catalog.dto.CategorySummary;
import com.alfredontdev.coffeevibes.catalog.dto.ModifierResponse;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.dto.SizeResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.entity.ProductSize;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class ProductMapper {

    /** Full shape: category, sizes and modifiers (sorted by id for deterministic order). Call inside a transaction (lazy collections). */
    public ProductResponse toResponse(Product p) {
        CategorySummary category = new CategorySummary(
                p.getCategory().getId(), p.getCategory().getName(), p.getCategory().getSlug());
        List<SizeResponse> sizes = p.getSizes().stream()
                .sorted(Comparator.comparing(ProductSize::getId))
                .map(s -> new SizeResponse(s.getId(), p.getId(), s.getSize(), money(s.getPrice())))
                .toList();
        List<ModifierResponse> modifiers = p.getModifiers().stream()
                .sorted(Comparator.comparing(ProductModifier::getId))
                .map(m -> new ModifierResponse(m.getId(), p.getId(), m.getName(), money(m.getExtraPrice())))
                .toList();
        return build(p, category, sizes, modifiers);
    }

    /** Scalar shape (Express returns this from PATCH stock / soft delete, which do not `include`). */
    public ProductResponse toFlatResponse(Product p) {
        return build(p, null, null, null);
    }

    private ProductResponse build(Product p, CategorySummary category,
                                  List<SizeResponse> sizes, List<ModifierResponse> modifiers) {
        return new ProductResponse(
                p.getId(), p.getName(), p.getDescription(), p.getImageUrl(),
                p.getCategory().getId(), p.getProductType(), p.getHasSizes(),
                money(p.getBasePrice()), p.getStock(), p.getIsActive(),
                instant(p.getCreatedAt()), instant(p.getUpdatedAt()),
                category, sizes, modifiers);
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
