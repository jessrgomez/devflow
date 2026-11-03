package com.devflow.user;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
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

    /**
     * Locks every active admin who can sign in until the transaction ends, so two admins demoting
     * or deactivating each other at the same time can't leave the workspace without one.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select u from User u
            where u.role = 'admin' and u.active = true and u.passwordHash is not null and u.deletedAt is null""")
    List<User> lockUsableAdmins();

    /** Active admins who can sign in, apart from one person (pass "" to count everyone). */
    @Query("""
            select count(u) from User u
            where u.role = 'admin' and u.active = true and u.passwordHash is not null and u.deletedAt is null
              and u.id <> :exceptUserId""")
    long countUsableAdminsExcept(String exceptUserId);

    /**
     * One tab of the Team page.
     *   status        active | deactivated | removed
     *   pattern       "%text%" (lower case, % and _ escaped with !) matched against name and email, or null
     *   role          a role value, or null for every role
     *   eligibleOnly  only accounts deactivated at or before removableBefore (eligible for removal)
     */
    @Query("""
            select u from User u
            where ((:status = 'active' and u.active = true and u.deletedAt is null)
                or (:status = 'deactivated' and u.active = false and u.deletedAt is null)
                or (:status = 'removed' and u.deletedAt is not null))
              and (:pattern is null
                or lower(u.name) like :pattern escape '!' or lower(u.email) like :pattern escape '!')
              and (:role is null or u.role = :role)
              and (:eligibleOnly = false or u.deactivatedAt <= :removableBefore)""")
    Page<User> search(String status, String pattern, String role, boolean eligibleOnly, Instant removableBefore,
            Pageable pageable);

    /** How many accounts each tab has, with the same search and role filter. */
    @Query("""
            select new com.devflow.user.AccountCounts(
                coalesce(sum(case when u.active = true and u.deletedAt is null then 1 else 0 end), 0),
                coalesce(sum(case when u.active = false and u.deletedAt is null then 1 else 0 end), 0),
                coalesce(sum(case when u.deletedAt is not null then 1 else 0 end), 0))
            from User u
            where (:pattern is null
                or lower(u.name) like :pattern escape '!' or lower(u.email) like :pattern escape '!')
              and (:role is null or u.role = :role)""")
    AccountCounts countByStatus(String pattern, String role);

    /**
     * Global search: people who can sign in (active, not removed) by name, email, job title,
     * or role (exact role value), who are on one of projectIds (unless everyone may be listed).
     * Name matches first.
     */
    @Query("""
            select u from User u
            where u.active = true and u.deletedAt is null
              and (lower(u.name) like :pattern escape '!' or lower(u.email) like :pattern escape '!'
                or lower(u.title) like :pattern escape '!' or u.role = :exact)
              and (:everyone = true
                or u.id in (select m.userId from Project p join p.members m where p.id in :projectIds))
            order by case when lower(u.name) like :prefix escape '!' then 0
                          when lower(u.name) like :pattern escape '!' then 1
                          else 2 end, u.name""")
    List<User> searchPeople(String pattern, String prefix, String exact, boolean everyone,
            Collection<String> projectIds, Limit limit);
}
