package com.wilton.playground.game.repository;

import com.cosium.spring.data.jpa.entity.graph.domain2.EntityGraph;
import com.cosium.spring.data.jpa.entity.graph.repository.EntityGraphJpaRepository;
import com.wilton.playground.domain.game.Game;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Set;

public interface GameRepository extends EntityGraphJpaRepository<Game, Long>, JpaSpecificationExecutor<Game> {
    List<Game> findAllByTeamInstances_IdIn(Set<Long> teamInstanceIds);

    List<Game> findAll(Specification<Game> spec, EntityGraph entityGraph);
}
