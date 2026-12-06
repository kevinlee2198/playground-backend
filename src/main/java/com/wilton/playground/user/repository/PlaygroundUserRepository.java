package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaygroundUserRepository extends JpaRepository<PlaygroundUser, Long> {
    Optional<PlaygroundUser> findByUsername(String username);

    Optional<PlaygroundUser> findByKeycloakSub(String keycloakSub);

    Window<PlaygroundUser> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    List<AthleticProfileVisibilityRow> findAthleticProfileVisibilityByIdIn(Collection<Long> ids);

    long countByIdIn(Set<Long> ids);
}
