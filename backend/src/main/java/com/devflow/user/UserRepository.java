package com.devflow.user;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, String> {

    List<User> findAllByOrderByNameAsc();

    /** The users with these IDs, by ID (unknown IDs are left out). */
    default Map<String, User> findAllByIdAsMap(Collection<String> ids) {
        return findAllById(ids).stream().collect(Collectors.toMap(User::getId, Function.identity()));
    }

    /** Emails are compared without case (the column's collation is case-insensitive too). */
    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    /** Active admins who can sign in, apart from one person (pass "" to count everyone). */
    @Query("""
            select count(u) from User u
            where u.role = 'admin' and u.active = true and u.passwordHash is not null and u.id <> :exceptUserId""")
    long countUsableAdminsExcept(String exceptUserId);
}
