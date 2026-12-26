package com.alfredontdev.coffeevibes.catalog;

import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.category;
import static com.alfredontdev.coffeevibes.catalog.CatalogFixtures.product;
import static org.assertj.core.api.Assertions.assertThat;

import com.alfredontdev.coffeevibes.catalog.entity.Category;
import com.alfredontdev.coffeevibes.catalog.entity.Product;
import com.alfredontdev.coffeevibes.catalog.entity.ProductModifier;
import com.alfredontdev.coffeevibes.catalog.entity.ProductSize;
import com.alfredontdev.coffeevibes.catalog.entity.Size;
import com.alfredontdev.coffeevibes.catalog.repository.ActiveProductRef;
import com.alfredontdev.coffeevibes.catalog.repository.CategoryRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductRepository;
import com.alfredontdev.coffeevibes.catalog.repository.ProductSpecifications;
import com.alfredontdev.coffeevibes.shared.support.PostgresTestContainerConfig;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Import(PostgresTestContainerConfig.class)
class CatalogRepositoryTest {

    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired EntityManager em;

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    @Test
    void findForUpdateByIdReturnsTheProductUnderAWriteLock() {
        Category cafe = categories.save(category("Café", "cafe"));
        Product latte = products.save(product(cafe, "Latte", "bebida", "4.50"));
        em.flush();
        em.clear();

        Product locked = products.findForUpdateById(latte.getId()).orElseThrow();

        assertThat(locked.getName()).isEqualTo("Latte");
        assertThat(em.getLockMode(locked)).isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        assertThat(products.findForUpdateById(-1)).isEmpty();
    }

    @Test
    void mapsProductWithSizesAndModifiersAgainstThePrismaSchema() {
        Category cafe = categories.save(category("Café", "cafe"));
        Product latte = products.save(product(cafe, "Latte", "bebida", "4.50"));
        em.persist(new ProductSize(latte, Size.SMALL, new BigDecimal("3.50")));
        em.persist(new ProductModifier(latte, "Leche de avena", new BigDecimal("0.80")));
        em.flush();
        em.clear();

        Product loaded = products.findDetailedById(latte.getId()).orElseThrow();

        assertThat(loaded.getCategory().getSlug()).isEqualTo("cafe");
        assertThat(loaded.getBasePrice()).isEqualByComparingTo("4.50");
        assertThat(loaded.getIsActive()).isTrue();
        assertThat(loaded.getHasSizes()).isFalse();
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        assertThat(loaded.getSizes()).singleElement().satisfies(s -> {
            assertThat(s.getSize()).isEqualTo(Size.SMALL);
            assertThat(s.getPrice()).isEqualByComparingTo("3.50");
        });
        assertThat(loaded.getModifiers()).singleElement()
                .satisfies(m -> assertThat(m.getName()).isEqualTo("Leche de avena"));
    }

    @Test
    void activeSpecFiltersByCategoryAndTypeAndPagesNewestFirst() {
        Category cafe = categories.save(category("Café", "cafe"));
        Category accesorios = categories.save(category("Accesorios", "accesorios"));
        Product a = products.save(product(cafe, "A", "grano", "10.00"));
        Product b = products.save(product(cafe, "B", "grano", "11.00"));
        Product hidden = product(cafe, "Oculto", "grano", "12.00");
        hidden.setIsActive(false);
        products.save(hidden);
        products.save(product(accesorios, "C", "accesorio", "5.00"));
        em.flush();
        em.clear();

        Page<Product> all = products.findAll(ProductSpecifications.active(null, null), PageRequest.of(0, 2, NEWEST_FIRST));
        Page<Product> cafeGrano = products.findAll(ProductSpecifications.active(cafe.getId(), "grano"), PageRequest.of(0, 10, NEWEST_FIRST));

        assertThat(all.getTotalElements()).isEqualTo(3);
        assertThat(all.getContent()).hasSize(2);
        assertThat(all.getContent().get(0).getName()).isEqualTo("C");
        assertThat(cafeGrano.getContent()).extracting(Product::getName).containsExactly("B", "A");
        assertThat(cafeGrano.getContent().get(0).getId()).isGreaterThan(a.getId()).isEqualTo(b.getId());
    }

    @Test
    void activeRefsListsOnlyActiveProducts() {
        Category cafe = categories.save(category("Café", "cafe"));
        Product visible = products.save(product(cafe, "Visible", "grano", "10.00"));
        Product hidden = product(cafe, "Oculto", "grano", "12.00");
        hidden.setIsActive(false);
        products.save(hidden);

        List<ActiveProductRef> refs = products.findActiveRefs();

        assertThat(refs).extracting(ActiveProductRef::getId).containsExactly(visible.getId());
        assertThat(refs.get(0).getCategoryId()).isEqualTo(cafe.getId());
    }

    @Test
    void activeRefsComeBackOrderedById() {
        Category cafe = categories.save(category("Café", "cafe"));
        Product a = products.save(product(cafe, "A", "grano", "10.00"));
        Product b = products.save(product(cafe, "B", "grano", "10.00"));
        Product c = products.save(product(cafe, "C", "grano", "10.00"));

        assertThat(products.findActiveRefs()).extracting(ActiveProductRef::getId)
                .containsExactly(a.getId(), b.getId(), c.getId());
    }

    @Test
    void slugLookups() {
        categories.save(category("Café", "cafe"));

        assertThat(categories.existsBySlug("cafe")).isTrue();
        assertThat(categories.existsBySlug("te")).isFalse();
        assertThat(categories.findBySlug("cafe")).isPresent();
    }
}
