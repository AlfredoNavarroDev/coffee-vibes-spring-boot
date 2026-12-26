package com.alfredontdev.coffeevibes.catalog.service;

import com.alfredontdev.coffeevibes.catalog.dto.CreateProductRequest;
import com.alfredontdev.coffeevibes.catalog.dto.ProductPage;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.dto.UpdateProductRequest;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.mapper.ProductMapper;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductSpecifications;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import com.alfredontdev.coffeevibes.shared.error.BadRequestException;
import com.alfredontdev.coffeevibes.shared.error.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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

    @Transactional
    public ProductResponse create(CreateProductRequest request) {
        Product product = new Product();
        product.setName(request.name());
        product.setDescription(request.description());
        product.setImageUrl(request.imageUrl());
        product.setCategory(findCategory(request.categoryId()));
        product.setProductType(checkType(request.productType()));
        product.setHasSizes(Boolean.TRUE.equals(request.hasSizes()));
        product.setBasePrice(request.basePrice());
        product.setStock(request.stock() == null ? 0 : request.stock());
        product.setIsActive(true);
        return mapper.toResponse(products.save(product));
    }

    @Transactional
    public ProductResponse update(Integer id, UpdateProductRequest request) {
        Product product = products.findForUpdateById(id).orElseThrow(ProductService::notFound);
        if (request.name() != null) product.setName(request.name());
        if (request.description() != null) product.setDescription(request.description());
        if (request.imageUrl() != null) product.setImageUrl(request.imageUrl());
        if (request.categoryId() != null) product.setCategory(findCategory(request.categoryId()));
        if (request.productType() != null) product.setProductType(checkType(request.productType()));
        if (request.hasSizes() != null) product.setHasSizes(request.hasSizes());
        if (request.basePrice() != null) product.setBasePrice(request.basePrice());
        if (request.stock() != null) product.setStock(request.stock());
        products.flush(); // fire @PreUpdate so the response carries the fresh updatedAt
        return mapper.toResponse(product);
    }

    @Transactional
    public ProductResponse updateStock(Integer id, Integer stock) {
        Product product = products.findForUpdateById(id).orElseThrow(ProductService::notFound);
        product.setStock(stock);
        products.flush(); // fire @PreUpdate so the response carries the fresh updatedAt
        return mapper.toFlatResponse(product);
    }

    /** Soft delete: Express only checks the product exists, not that it is active. */
    @Transactional
    public void delete(Integer id) {
        Product product = products.findForUpdateById(id).orElseThrow(ProductService::notFound);
        product.setIsActive(false);
    }

    private String checkType(String productType) {
        if (!products.productTypeExists(productType)) {
            throw new BadRequestException("productType", "Tipo de producto inválido");
        }
        return productType;
    }

    private Category findCategory(Integer id) {
        return categories.findById(id).orElseThrow(() ->
                new NotFoundException("Categoría no encontrada"));
    }

    static NotFoundException notFound() {
        return new NotFoundException("Producto no encontrado");
    }
}
