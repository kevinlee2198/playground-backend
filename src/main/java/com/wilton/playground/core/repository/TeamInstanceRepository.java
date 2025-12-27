package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.TeamInstance;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TeamInstanceRepository extends JpaRepository<TeamInstance, Long> {
    Window<TeamInstance> findByGameId(Long gameId, ScrollPosition position, Limit limit, Sort sort);

    List<TeamInstance> findAllByIdIn(Set<Long> ids);
}
