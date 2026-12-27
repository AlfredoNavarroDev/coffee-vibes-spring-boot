package com.alfredontdev.coffeevibes.catalog.repository;

import com.alfredontdev.coffeevibes.catalog.entity.Product;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, Integer>, JpaSpecificationExecutor<Product> {

    @Override
    @EntityGraph(attributePaths = "category")
    Page<Product> findAll(Specification<Product> spec, Pageable pageable);

    @EntityGraph(attributePaths = "category")
    Optional<Product> findDetailedById(Integer id);

    /** Row lock for writes; no join fetch so FOR UPDATE never lands on an outer join. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id = :id")
    Optional<Product> findForUpdateById(@Param("id") Integer id);

    @Query("select p.category.id as categoryId, p.id as id from Product p where p.isActive = true order by p.id")
    List<ActiveProductRef> findActiveRefs();

    /** "ProductType" is reference data with no entity of its own. */
    @Query(nativeQuery = true, value = "select exists(select 1 from \"ProductType\" where \"code\" = :code)")
    boolean productTypeExists(@Param("code") String code);

    /**
     * Check and decrement in one statement, so concurrent orders cannot oversell. It clears the persistence
     * context: products loaded before the call are detached and re-read with the new stock.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Product p set p.stock = p.stock - :quantity, p.updatedAt = :now "
            + "where p.id = :id and p.isActive = true and p.stock >= :quantity")
    int takeStock(@Param("id") Integer id, @Param("quantity") int quantity, @Param("now") Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update Product p set p.stock = p.stock + :quantity, p.updatedAt = :now where p.id = :id")
    int returnStock(@Param("id") Integer id, @Param("quantity") int quantity, @Param("now") Instant now);
}
