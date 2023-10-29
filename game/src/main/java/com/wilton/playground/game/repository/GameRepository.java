package com.wilton.playground.game.repository;

import com.wilton.playground.game.domain.Game;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GameRepository extends JpaRepository<Game, Long> {
    @EntityGraph(attributePaths = {"teamInstances"})
    Optional<Game> findEagerById(Long id);

    @EntityGraph(attributePaths = {"teamInstances"})
    List<Game> findAllEagerByIdIn(Iterable<Long> ids);
}
