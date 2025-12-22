package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Player;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerRepository extends JpaRepository<Player, Long> {

    Optional<Player> findByCreatedBy(String createdBy);
}
