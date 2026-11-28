package com.wilton.playground.core.repository.sport.pickleball;

import com.wilton.playground.core.domain.sport.PickleballTeamMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PickleballTeamMetadataRepository extends JpaRepository<PickleballTeamMetadata, Long> {
    Optional<PickleballTeamMetadata> findByTeamInstance_Id(Long teamInstanceId);

    @EntityGraph(attributePaths = "games")
    Window<PickleballTeamMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
