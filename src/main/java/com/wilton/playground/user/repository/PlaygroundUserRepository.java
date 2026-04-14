package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PlaygroundUserRepository extends JpaRepository<PlaygroundUser, Long> {
    Optional<PlaygroundUser> findByUsername(String username);

    Optional<PlaygroundUser> findByKeycloakSub(String keycloakSub);

    Window<PlaygroundUser> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    /**
     * Returns the user IDs associated with the given player IDs by joining the player table.
     * Uses native SQL to avoid a cross-module JPQL entity reference from the user module to the
     * core module's Player entity.
     */
    @Query(
            value =
                    "SELECT u.id FROM playground_user u INNER JOIN player p ON p.user_id = u.id WHERE p.id IN :playerIds",
            nativeQuery = true)
    List<Long> findUserIdsByPlayerIds(@Param("playerIds") Collection<Long> playerIds);
}
