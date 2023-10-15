package com.wilton.playground.game.repository;

import com.wilton.playground.game.domain.Player;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerRepository extends JpaRepository<Player, Long> {
}
