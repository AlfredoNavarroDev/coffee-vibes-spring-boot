package com.alfredontdev.coffeevibes.catalog.service;

import com.alfredontdev.coffeevibes.catalog.dto.CategoryResponse;
import com.alfredontdev.coffeevibes.catalog.dto.ProductIdResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.repository.ActiveProductRef;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import com.alfredontdev.coffeevibes.shared.error.ConflictException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import java.text.Normalizer;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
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
        String slug = requireSlug(name);
        if (categories.existsBySlug(slug)) {
            throw new ConflictException("La categoría ya existe");
        }
        try {
            return flat(categories.saveAndFlush(new Category(name, slug)));
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("La categoría ya existe"); // lost the race against a concurrent create
        }
    }

    @Transactional
    public CategoryResponse update(Integer id, String name) {
        Category category = categories.findById(id).orElseThrow(() ->
                new NotFoundException("Categoría no encontrada"));
        String slug = requireSlug(name);
        categories.findBySlug(slug)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new ConflictException("Ya existe una categoría con ese nombre");
                });
        category.setName(name);
        category.setSlug(slug);
        try {
            return flat(categories.saveAndFlush(category));
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("Ya existe una categoría con ese nombre");
        }
    }

    /** Same rule as Express: lower-case, strip diacritics, non [a-z0-9] runs become "-", trim "-". */
    public static String slugify(String text) {
        String decomposed = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return decomposed
                .replaceAll("[\\u0300-\\u036f]", "")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
    }

    private static String requireSlug(String name) {
        String slug = slugify(name);
        if (slug.isEmpty()) {
            throw new BadRequestException("name", "Nombre inválido");
        }
        return slug;
    }

    private static CategoryResponse flat(Category c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getSlug(), null);
    }
}
