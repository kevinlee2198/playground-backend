package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Player;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerRepository extends JpaRepository<Player, Long> {
    Optional<Player> findByCreatedBy(String createdBy);

    Window<Player> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);

    Window<Player> findByCreatedByIn(Collection<String> createdByIds, ScrollPosition position, Limit limit, Sort sort);
}
