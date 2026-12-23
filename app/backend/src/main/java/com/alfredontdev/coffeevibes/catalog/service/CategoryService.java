package com.alfredontdev.coffeevibes.catalog.service;

import com.alfredontdev.coffeevibes.catalog.dto.CategoryResponse;
import com.alfredontdev.coffeevibes.catalog.dto.ProductIdResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.repository.ActiveProductRef;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.text.Normalizer;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private final CategoryRepository categories;
    private final ProductRepository products;

    public CategoryService(CategoryRepository categories, ProductRepository products) {
        this.categories = categories;
        this.products = products;
    }

    @Transactional(readOnly = true)
    public List<CategoryResponse> list() {
        Map<Integer, List<ProductIdResponse>> activeByCategory = products.findActiveRefs().stream()
                .collect(Collectors.groupingBy(ActiveProductRef::getCategoryId,
                        Collectors.mapping(r -> new ProductIdResponse(r.getId()), Collectors.toList())));
        return categories.findAll(Sort.by("name")).stream()
                .map(c -> new CategoryResponse(c.getId(), c.getName(), c.getSlug(),
                        activeByCategory.getOrDefault(c.getId(), List.of())))
                .toList();
    }

    @Transactional
    public CategoryResponse create(String name) {
        String slug = slugify(name);
        if (categories.existsBySlug(slug)) {
            throw new AppException(HttpStatus.CONFLICT, "CONFLICT", "La categoría ya existe");
        }
        return flat(categories.save(new Category(name, slug)));
    }

    @Transactional
    public CategoryResponse update(Integer id, String name) {
        Category category = categories.findById(id).orElseThrow(() ->
                new AppException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Categoría no encontrada"));
        String slug = slugify(name);
        categories.findBySlug(slug)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new AppException(HttpStatus.CONFLICT, "CONFLICT", "Ya existe una categoría con ese nombre");
                });
        category.setName(name);
        category.setSlug(slug);
        return flat(categories.save(category));
    }

    /** Same rule as Express: lower-case, strip diacritics, non [a-z0-9] runs become "-", trim "-". */
    public static String slugify(String text) {
        String decomposed = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return decomposed
                .replaceAll("[\\u0300-\\u036f]", "")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
    }

    private static CategoryResponse flat(Category c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getSlug(), null);
    }
}
