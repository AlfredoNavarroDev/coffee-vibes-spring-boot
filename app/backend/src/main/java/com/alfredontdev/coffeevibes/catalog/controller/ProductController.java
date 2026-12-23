package com.alfredontdev.coffeevibes.catalog.controller;

import com.alfredontdev.coffeevibes.catalog.dto.ProductPage;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.service.ProductService;
import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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
}
