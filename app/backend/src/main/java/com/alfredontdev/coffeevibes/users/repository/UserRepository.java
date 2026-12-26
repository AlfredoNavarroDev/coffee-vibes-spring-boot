package com.alfredontdev.coffeevibes.users.repository;

import com.alfredontdev.coffeevibes.users.entity.User;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Integer> {

    Optional<User> findByEmail(String email);

    Optional<User> findByGoogleId(String googleId);

    /** Native because Order and Address have no entities until their own migration stages. */
    @Query(nativeQuery = true, value = """
            select u."id" as "userId",
                   (select count(*) from "Order" o where o."userId" = u."id") as "orders",
                   (select count(*) from "Address" a where a."userId" = u."id") as "addresses"
            from "User" u
            """)
    List<UserCounts> findCounts();
}
