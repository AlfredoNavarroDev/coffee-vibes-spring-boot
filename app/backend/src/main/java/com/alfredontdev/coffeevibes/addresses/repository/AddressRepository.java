package com.alfredontdev.coffeevibes.addresses.repository;

import com.alfredontdev.coffeevibes.addresses.entity.Address;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AddressRepository extends JpaRepository<Address, Integer> {

    List<Address> findByUserIdOrderByIdDesc(Integer userId);

    /**
     * Runs immediately, before any pending insert or update, because the one-default index is not deferrable.
     * {@code keepId} is the address being edited; pass 0 to unset every default (ids start at 1).
     */
    @Modifying
    @Query("update Address a set a.isDefault = false "
            + "where a.userId = :userId and a.isDefault = true and a.id <> :keepId")
    int unsetDefault(@Param("userId") Integer userId, @Param("keepId") Integer keepId);
}
