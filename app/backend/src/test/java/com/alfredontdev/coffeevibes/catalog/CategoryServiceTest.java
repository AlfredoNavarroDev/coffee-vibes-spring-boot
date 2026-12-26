package com.alfredontdev.coffeevibes.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.alfredontdev.coffeevibes.catalog.dto.CategoryResponse;
import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.repository.ActiveProductRef;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.service.CategoryService;
import com.alfredontdev.coffeevibes.shared.error.AppException;
import com.alfredontdev.coffeevibes.shared.error.ConflictException;
import org.springframework.dao.DataIntegrityViolationException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock CategoryRepository categories;
    @Mock ProductRepository products;
    @InjectMocks CategoryService service;

    private static Category category(int id, String name, String slug) {
        Category c = new Category(name, slug);
        c.setId(id);
        return c;
    }

    private static ActiveProductRef ref(int categoryId, int id) {
        return new ActiveProductRef() {
            public Integer getCategoryId() { return categoryId; }
            public Integer getId() { return id; }
        };
    }

    @Test
    void slugifyStripsAccentsAndCollapsesSeparators() {
        assertThat(CategoryService.slugify("Café Molido!")).isEqualTo("cafe-molido");
        assertThat(CategoryService.slugify("  Té & Infusiones  ")).isEqualTo("te-infusiones");
        assertThat(CategoryService.slugify("ÑANDÚ")).isEqualTo("nandu");
    }

    @Test
    void listGroupsActiveProductIdsPerCategory() {
        when(categories.findAll(Sort.by("name"))).thenReturn(List.of(
                category(1, "Accesorios", "accesorios"), category(2, "Café", "cafe")));
        when(products.findActiveRefs()).thenReturn(List.of(ref(2, 10), ref(2, 11)));

        List<CategoryResponse> result = service.list();

        assertThat(result).extracting(CategoryResponse::name).containsExactly("Accesorios", "Café");
        assertThat(result.get(0).products()).isEmpty();
        assertThat(result.get(1).products()).extracting(p -> p.id()).containsExactly(10, 11);
    }

    @Test
    void createStoresNameAndGeneratedSlug() {
        when(categories.existsBySlug("cafe-molido")).thenReturn(false);
        when(categories.saveAndFlush(any(Category.class))).thenAnswer(i -> i.getArgument(0));

        CategoryResponse created = service.create("Café Molido");

        assertThat(created.name()).isEqualTo("Café Molido");
        assertThat(created.slug()).isEqualTo("cafe-molido");
        assertThat(created.products()).isNull();
    }

    @Test
    void createWithExistingSlugIs409() {
        when(categories.existsBySlug("cafe")).thenReturn(true);

        assertThatThrownBy(() -> service.create("Café"))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.code()).isEqualTo("CONFLICT");
                    assertThat(e.getMessage()).isEqualTo("La categoría ya existe");
                });
        verify(categories, never()).saveAndFlush(any());
    }

    @Test
    void updateUnknownCategoryIs404() {
        when(categories.findById(9)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(9, "X"))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(e.code()).isEqualTo("NOT_FOUND");
                    assertThat(e.getMessage()).isEqualTo("Categoría no encontrada");
                });
    }

    @Test
    void updateToSlugOfAnotherCategoryIs409() {
        when(categories.findById(1)).thenReturn(Optional.of(category(1, "Té", "te")));
        when(categories.findBySlug("cafe")).thenReturn(Optional.of(category(2, "Café", "cafe")));

        assertThatThrownBy(() -> service.update(1, "Café"))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).isEqualTo("Ya existe una categoría con ese nombre");
                });
    }

    @Test
    void updateKeepingItsOwnSlugIsAllowed() {
        Category own = category(1, "Cafe", "cafe");
        when(categories.findById(1)).thenReturn(Optional.of(own));
        when(categories.findBySlug("cafe")).thenReturn(Optional.of(own));
        when(categories.saveAndFlush(any(Category.class))).thenAnswer(i -> i.getArgument(0));

        CategoryResponse updated = service.update(1, "Café");

        assertThat(updated.name()).isEqualTo("Café");
        assertThat(updated.slug()).isEqualTo("cafe");
    }

    @Test
    void createLosingTheSlugRaceIs409() {
        when(categories.existsBySlug("cafe")).thenReturn(false);
        when(categories.saveAndFlush(any(Category.class))).thenThrow(new DataIntegrityViolationException("dup"));

        assertThatThrownBy(() -> service.create("Café"))
                .isInstanceOf(ConflictException.class)
                .hasMessage("La categoría ya existe");
    }

    @Test
    void updateLosingTheSlugRaceIs409() {
        when(categories.findById(1)).thenReturn(Optional.of(category(1, "Té", "te")));
        when(categories.findBySlug("cafe")).thenReturn(Optional.empty());
        when(categories.saveAndFlush(any(Category.class))).thenThrow(new DataIntegrityViolationException("dup"));

        assertThatThrownBy(() -> service.update(1, "Café"))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Ya existe una categoría con ese nombre");
    }

    @Test
    void slugifyIsLocaleIndependent() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            assertThat(CategoryService.slugify("ICE")).isEqualTo("ice");
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    void createRejectsANameWithoutLettersOrDigits() {
        assertThatThrownBy(() -> service.create("!!!"))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(categories, never()).saveAndFlush(any());
    }
}
