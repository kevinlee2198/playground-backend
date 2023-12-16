package com.wilton.playground.game.repository;

import com.wilton.playground.domain.game.Player;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PlayerRepository extends JpaRepository<Player, Long> {

    Optional<Player> findByCreatedBy(String createdBy);
}
