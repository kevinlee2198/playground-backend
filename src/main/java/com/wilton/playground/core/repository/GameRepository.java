package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Game;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameRepository extends JpaRepository<Game, Long> {
    List<Game> findAllByTeamInstances_IdIn(Set<Long> teamInstanceIds);
}
