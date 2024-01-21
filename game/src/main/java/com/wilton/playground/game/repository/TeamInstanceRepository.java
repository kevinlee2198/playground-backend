package com.wilton.playground.game.repository;

import com.cosium.spring.data.jpa.entity.graph.domain2.EntityGraph;
import com.wilton.playground.domain.game.TeamInstance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Set;

public interface TeamInstanceRepository extends JpaRepository<TeamInstance, Long> {
    List<TeamInstance> findAllByGame_IdIn(Set<Long> gameIds, EntityGraph entityGraph);

    List<TeamInstance> findAllByIdIn(Set<Long> ids, EntityGraph entityGraph);
}
