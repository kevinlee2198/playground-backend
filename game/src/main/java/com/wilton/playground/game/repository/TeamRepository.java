package com.wilton.playground.game.repository;

import com.wilton.playground.domain.game.Team;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeamRepository extends JpaRepository<Team, Long> {
}
