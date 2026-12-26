package com.alfredontdev.coffeevibes.users.repository;

import com.alfredontdev.coffeevibes.users.entity.Role;
import com.alfredontdev.coffeevibes.users.entity.User;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Integer> {

    /** lower() on both sides matches the unique index; findByEmailIgnoreCase would use upper() and skip it. */
    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmail(@Param("email") String email);

    Optional<User> findByGoogleId(String googleId);

    boolean existsByRole(Role role);

    /** Serializes writes to a user's addresses until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> lockById(@Param("id") Integer id);

    /** Native because Order and Address have no entities until their own migration stages. */
    @Query(nativeQuery = true, value = """
            select u."id" as "userId",
                   (select count(*) from "Order" o where o."userId" = u."id") as "orders",
                   (select count(*) from "Address" a where a."userId" = u."id") as "addresses"
            from "User" u
            """)
    List<UserCounts> findCounts();
}
