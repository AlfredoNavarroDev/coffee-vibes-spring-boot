package com.alfredontdev.coffeevibes.catalog.repository;

import com.alfredontdev.coffeevibes.catalog.entity.Product;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;

public final class ProductSpecifications {

    private ProductSpecifications() {}

    /** Active products, optionally filtered; a null or empty filter is ignored (Express truthiness). */
    public static Specification<Product> active(Integer categoryId, String productType) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isTrue(root.get("isActive")));
            if (categoryId != null) {
                predicates.add(cb.equal(root.get("category").get("id"), categoryId));
            }
            if (productType != null && !productType.isEmpty()) {
                predicates.add(cb.equal(root.get("productType"), productType));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
