package com.wilton.playground.user.repository;

import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaygroundUserRepository extends JpaRepository<PlaygroundUser, String> {
    Optional<PlaygroundUser> findByUsername(String username);

    Window<PlaygroundUser> findByIdIn(Collection<String> ids, ScrollPosition position, Limit limit, Sort sort);

    Window<PlaygroundUser> findByPlayer_IdIn(
            Collection<Long> playerIds, ScrollPosition position, Limit limit, Sort sort);
}
