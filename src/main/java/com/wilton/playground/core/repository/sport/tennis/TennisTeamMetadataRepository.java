package com.wilton.playground.core.repository.sport.tennis;

import com.wilton.playground.core.domain.sport.TennisTeamMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TennisTeamMetadataRepository extends JpaRepository<TennisTeamMetadata, Long> {
    Optional<TennisTeamMetadata> findByTeamInstance_Id(Long teamInstanceId);

    @EntityGraph(attributePaths = "sets")
    Window<TennisTeamMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
