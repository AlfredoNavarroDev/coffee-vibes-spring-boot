package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.catalog.dto.CreateProductRequest;
import com.alfredontdev.coffeevibes.catalog.dto.ProductPage;
import com.alfredontdev.coffeevibes.catalog.dto.ProductResponse;
import com.alfredontdev.coffeevibes.catalog.dto.UpdateProductRequest;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.mapper.ProductMapper;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.service.ProductService;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock ProductRepository products;
    @Mock CategoryRepository categories;
    ProductService service;

    @BeforeEach
    void setUp() {
        service = new ProductService(products, categories, new ProductMapper());
    }

    private static Product savedProduct(int id, boolean active) {
        Category c = category("Café", "cafe");
        c.setId(1);
        Product p = product(c, "Latte", "bebida", "4.5");
        p.setId(id);
        p.setIsActive(active);
        return p;
    }

    @SuppressWarnings("unchecked")
    private Pageable listAndCapturePageable(Integer page, Integer limit) {
        when(products.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 1), 0));
        service.list(null, null, page, limit);
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(products).findAll(any(Specification.class), captor.capture());
        return captor.getValue();
    }

    @Test
    void listDefaultsToPageOneLimitTwenty() {
        Pageable pageable = listAndCapturePageable(null, null);

        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(20);
        assertThat(pageable.getSort().toString()).isEqualTo("createdAt: DESC,id: DESC");
    }

    @Test
    void listClampsInvalidPageAndLimit() {
        Pageable pageable = listAndCapturePageable(0, -5);

        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(20);
    }

    @Test
    void listCapsLimitAtOneHundred() {
        Pageable pageable = listAndCapturePageable(3, 500);

        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getPageSize()).isEqualTo(100);
    }

    @Test
    @SuppressWarnings("unchecked")
    void listReturnsPaginationMetadata() {
        Page<Product> page = new PageImpl<>(List.of(savedProduct(1, true)), PageRequest.of(1, 1), 3);
        when(products.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);

        ProductPage result = service.list(null, null, 2, 1);

        assertThat(result.items()).hasSize(1);
        assertThat(result.pagination().page()).isEqualTo(2);
        assertThat(result.pagination().limit()).isEqualTo(1);
        assertThat(result.pagination().total()).isEqualTo(3);
        assertThat(result.pagination().totalPages()).isEqualTo(3);
    }

    @Test
    void getReturnsActiveProductWithRelations() {
        when(products.findDetailedById(5)).thenReturn(Optional.of(savedProduct(5, true)));

        ProductResponse response = service.get(5);

        assertThat(response.id()).isEqualTo(5);
        assertThat(response.category().slug()).isEqualTo("cafe");
        assertThat(response.sizes()).isEmpty();
        assertThat(response.modifiers()).isEmpty();
        assertThat(response.basePrice()).hasToString("4.50");
    }

    @Test
    void getInactiveProductIs404() {
        when(products.findDetailedById(5)).thenReturn(Optional.of(savedProduct(5, false)));

        assertThatThrownBy(() -> service.get(5))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.code()).isEqualTo("NOT_FOUND");
                    assertThat(e.getMessage()).isEqualTo("Producto no encontrado");
                });
    }

    @Test
    void getUnknownProductIs404() {
        when(products.findDetailedById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(9)).isInstanceOf(AppException.class);
    }

    @Test
    void createAppliesDefaultsAndReturnsFullResponse() {
        Category cafe = category("Café", "cafe");
        cafe.setId(1);
        when(categories.findById(1)).thenReturn(Optional.of(cafe));
        when(products.productTypeExists("bebida")).thenReturn(true);
        when(products.save(any(Product.class))).thenAnswer(i -> {
            Product p = i.getArgument(0);
            p.setId(7);
            return p;
        });

        ProductResponse created = service.create(new CreateProductRequest(
                "Latte", null, null, 1, "bebida", null, new BigDecimal("4.5"), null));

        assertThat(created.id()).isEqualTo(7);
        assertThat(created.hasSizes()).isFalse();
        assertThat(created.stock()).isZero();
        assertThat(created.isActive()).isTrue();
        assertThat(created.basePrice()).hasToString("4.50");
        assertThat(created.category().slug()).isEqualTo("cafe");
        assertThat(created.sizes()).isEmpty();
    }

    @Test
    void createWithUnknownCategoryIs404() {
        when(categories.findById(99)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(new CreateProductRequest(
                "Latte", null, null, 99, "bebida", null, new BigDecimal("4.5"), null)))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo("Categoría no encontrada");
                });
        verify(products, never()).save(any());
    }

    @Test
    void updateChangesOnlyProvidedFields() {
        Product existing = savedProduct(5, true);
        when(products.findForUpdateById(5)).thenReturn(Optional.of(existing));

        ProductResponse updated = service.update(5, new UpdateProductRequest(
                "Latte grande", null, null, null, null, null, new BigDecimal("5"), null));

        assertThat(updated.name()).isEqualTo("Latte grande");
        assertThat(updated.basePrice()).hasToString("5.00");
        assertThat(updated.productType()).isEqualTo("bebida");
        assertThat(existing.getCategory().getSlug()).isEqualTo("cafe");
    }

    @Test
    void updateCanMoveProductToAnotherCategory() {
        Product existing = savedProduct(5, true);
        Category te = category("Té", "te");
        te.setId(2);
        when(products.findForUpdateById(5)).thenReturn(Optional.of(existing));
        when(categories.findById(2)).thenReturn(Optional.of(te));

        ProductResponse updated = service.update(5, new UpdateProductRequest(
                null, null, null, 2, null, null, null, null));

        assertThat(updated.categoryId()).isEqualTo(2);
        assertThat(updated.category().slug()).isEqualTo("te");
    }

    @Test
    void updateUnknownProductIs404() {
        when(products.findForUpdateById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(9, new UpdateProductRequest(
                "X", null, null, null, null, null, null, null)))
                .isInstanceOf(AppException.class);
    }

    @Test
    void updateDoesNotRequireTheProductToBeActive() {
        when(products.findForUpdateById(5)).thenReturn(Optional.of(savedProduct(5, false)));

        ProductResponse updated = service.update(5, new UpdateProductRequest(
                "Renombrado", null, null, null, null, null, null, null));

        assertThat(updated.name()).isEqualTo("Renombrado");
    }

    @Test
    void updateStockReturnsFlatProduct() {
        Product existing = savedProduct(5, true);
        when(products.findForUpdateById(5)).thenReturn(Optional.of(existing));

        ProductResponse result = service.updateStock(5, 12);

        assertThat(result.stock()).isEqualTo(12);
        assertThat(result.category()).isNull();
        assertThat(result.sizes()).isNull();
        assertThat(result.modifiers()).isNull();
    }

    @Test
    void deleteSoftDeletesTheProduct() {
        Product existing = savedProduct(5, true);
        when(products.findForUpdateById(5)).thenReturn(Optional.of(existing));

        service.delete(5);

        assertThat(existing.getIsActive()).isFalse();
    }

    @Test
    void deleteUnknownProductIs404() {
        when(products.findForUpdateById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(9)).isInstanceOf(AppException.class);
    }

    @Test
    void createRejectsAnUnknownProductType() {
        CreateProductRequest request = new CreateProductRequest(
                "Latte", null, null, 1, "otro", false, new BigDecimal("4.50"), 0);
        when(categories.findById(1)).thenReturn(Optional.of(category("Café", "cafe")));

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.details()).extracting(d -> d.field()).containsExactly("productType"));
        verify(products, never()).save(any());
    }
}
