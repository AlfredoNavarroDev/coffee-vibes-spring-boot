package com.alfredontdev.coffeevibes.catalog.controller;

import com.alfredontdev.coffeevibes.catalog.dto.CreateProductRequest;
import com.alfredontdev.coffeevibes.catalog.dto.ProductPage;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.dto.StockRequest;
import com.alfredontdev.coffeevibes.catalog.dto.UpdateProductRequest;
import com.alfredontdev.coffeevibes.catalog.service.ProductService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService service;

    public ProductController(ProductService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<ProductResponse>> list(
            @RequestParam(required = false) Integer categoryId,
            @RequestParam(required = false) String productType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer limit) {
        ProductPage result = service.list(categoryId, productType, page, limit);
        return ApiResponse.page(result.items(), result.pagination());
    }

    @GetMapping("/{id}")
    public ApiResponse<ProductResponse> get(@PathVariable Integer id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) {
        return ApiResponse.ok(service.create(request), "Producto creado");
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductResponse> update(@PathVariable Integer id,
                                               @Valid @RequestBody UpdateProductRequest request) {
        return ApiResponse.ok(service.update(id, request), "Producto actualizado");
    }

    @PatchMapping("/{id}/stock")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<ProductResponse> updateStock(@PathVariable Integer id,
                                                    @Valid @RequestBody StockRequest request) {
        return ApiResponse.ok(service.updateStock(id, request.stock()), "Stock actualizado");
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> delete(@PathVariable Integer id) {
        service.delete(id);
        return ApiResponse.message("Producto eliminado");
    }
}
