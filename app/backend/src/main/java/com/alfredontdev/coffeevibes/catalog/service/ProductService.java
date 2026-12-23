package com.alfredontdev.coffeevibes.catalog.service;

import com.alfredontdev.coffeevibes.catalog.dto.ProductPage;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.mapper.ProductMapper;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductSpecifications;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

    static final int DEFAULT_LIMIT = 20;
    static final int MAX_LIMIT = 100;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final ProductRepository products;
    private final CategoryRepository categories;
    private final ProductMapper mapper;

    public ProductService(ProductRepository products, CategoryRepository categories, ProductMapper mapper) {
        this.products = products;
        this.categories = categories;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public ProductPage list(Integer categoryId, String productType, Integer page, Integer limit) {
        int pageNumber = (page == null || page < 1) ? 1 : page;
        int pageSize = (limit == null || limit < 1) ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);
        Page<Product> result = products.findAll(
                ProductSpecifications.active(categoryId, productType),
                PageRequest.of(pageNumber - 1, pageSize, NEWEST_FIRST));
        return new ProductPage(
                result.getContent().stream().map(mapper::toResponse).toList(),
                new ApiResponse.Pagination(pageNumber, pageSize, result.getTotalElements(), result.getTotalPages()));
    }

    @Transactional(readOnly = true)
    public ProductResponse get(Integer id) {
        Product product = products.findDetailedById(id)
                .filter(Product::getIsActive)
                .orElseThrow(ProductService::notFound);
        return mapper.toResponse(product);
    }

    static AppException notFound() {
        return new AppException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Producto no encontrado");
    }
}
