package com.wilton.playground.game.repository;

import com.wilton.playground.domain.game.Game;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface GameRepository extends JpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    @EntityGraph(attributePaths = {"teamInstances", "teamInstances.players", "livestreams"})
    Optional<Game> findEagerById(Long id);

    @EntityGraph(attributePaths = {"teamInstances", "teamInstances.players", "livestreams"})
    Page<Game> findAll(Specification<Game> spec, Pageable pageable);
}
