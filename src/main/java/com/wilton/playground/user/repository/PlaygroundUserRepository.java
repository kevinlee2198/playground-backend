package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.PlaygroundUser;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PlaygroundUserRepository extends JpaRepository<PlaygroundUser, Long> {
    Optional<PlaygroundUser> findByUsername(String username);

    Optional<PlaygroundUser> findByKeycloakSub(String keycloakSub);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<PlaygroundUser> findWithShareLockById(Long id);

    boolean existsByUsernameAndIdNot(String username, Long id);

    @Transactional
    @Modifying
    @Query("update PlaygroundUser u set u.username = :placeholder"
            + " where u.username = :username and u.keycloakSub <> :keycloakSub and u.lastModifiedDate <= :issuedAt")
    void releaseUsernameHeldByAnother(
            @Param("username") String username,
            @Param("keycloakSub") String keycloakSub,
            @Param("issuedAt") Instant issuedAt,
            @Param("placeholder") String placeholder);

    @Transactional
    @Modifying
    @Query("update PlaygroundUser u set u.username = :username, u.email = :email, u.firstName = :firstName,"
            + " u.lastName = :lastName, u.lastModifiedDate = instant where u.id = :id")
    void updateTokenFields(
            @Param("id") Long id,
            @Param("username") String username,
            @Param("email") String email,
            @Param("firstName") String firstName,
            @Param("lastName") String lastName);

    Window<PlaygroundUser> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    List<AthleticProfileVisibilityRow> findAthleticProfileVisibilityByIdIn(Collection<Long> ids);

    @Query("select u.id from PlaygroundUser u where u.id in :ids")
    Set<Long> findIdsByIdIn(@Param("ids") Collection<Long> ids);
}
