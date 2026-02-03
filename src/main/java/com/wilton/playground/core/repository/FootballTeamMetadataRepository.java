package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.FootballTeamMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FootballTeamMetadataRepository extends JpaRepository<FootballTeamMetadata, Long> {
    Optional<FootballTeamMetadata> findByTeamInstanceId(Long teamInstanceId);

    Window<FootballTeamMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
