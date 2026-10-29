package com.devflow.user;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, String> {

    List<User> findAllByOrderByNameAsc();

    /** The users with these IDs, by ID (unknown IDs are left out). */
    default Map<String, User> findAllByIdAsMap(Collection<String> ids) {
        return findAllById(ids).stream().collect(Collectors.toMap(User::getId, Function.identity()));
    }
}
