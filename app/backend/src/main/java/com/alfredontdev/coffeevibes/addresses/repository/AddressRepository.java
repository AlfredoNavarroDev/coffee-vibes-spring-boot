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
     * Call it before setting isDefault on a managed entity or persisting a new default, because the one-default
     * index is not deferrable. It does not clear the persistence context, so entities loaded earlier keep their
     * old isDefault. Pass keepId 0 to unset all.
     */
    @Modifying
    @Query("update Address a set a.isDefault = false "
            + "where a.userId = :userId and a.isDefault = true and a.id <> :keepId")
    int unsetDefault(@Param("userId") Integer userId, @Param("keepId") Integer keepId);
}
