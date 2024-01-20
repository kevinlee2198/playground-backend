package com.wilton.playground.game.repository;

import com.cosium.spring.data.jpa.entity.graph.repository.EntityGraphJpaRepository;
import com.wilton.playground.domain.game.Game;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface GameRepository extends EntityGraphJpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    @EntityGraph(attributePaths = {"teamInstances", "teamInstances.players", "livestreams"})
    Page<Game> findAll(Specification<Game> spec, Pageable pageable);
}
