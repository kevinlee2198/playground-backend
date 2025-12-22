package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.Team;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeamRepository extends JpaRepository<Team, Long> {
    List<Team> findAllByGame_IdIn(Set<Long> gameIds);

    List<Team> findAllByIdIn(Set<Long> ids);
}
