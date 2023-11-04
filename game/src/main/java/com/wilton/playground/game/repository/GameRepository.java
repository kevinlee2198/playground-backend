package com.wilton.playground.game.repository;

import com.wilton.playground.game.domain.Game;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface GameRepository extends JpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    @EntityGraph(attributePaths = {"teamInstances"})
    Optional<Game> findEagerById(Long id);
}
