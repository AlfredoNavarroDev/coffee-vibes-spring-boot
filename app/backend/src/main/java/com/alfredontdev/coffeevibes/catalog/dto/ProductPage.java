package com.alfredontdev.coffeevibes.catalog.dto;

import com.alfredontdev.coffeevibes.shared.api.ApiResponse;
import java.util.List;

public record ProductPage(List<ProductResponse> items, ApiResponse.Pagination pagination) {}
