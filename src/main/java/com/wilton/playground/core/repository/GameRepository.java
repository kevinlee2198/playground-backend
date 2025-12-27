package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Game;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface GameRepository extends JpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    List<Game> findAllByTeamInstances_IdIn(Set<Long> teamInstanceIds);
}
