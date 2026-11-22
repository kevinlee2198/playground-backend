package com.wilton.playground.core.repository.sport.basketball;

import com.wilton.playground.core.domain.sport.BasketballTeamMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BasketballTeamMetadataRepository extends JpaRepository<BasketballTeamMetadata, Long> {
    Optional<BasketballTeamMetadata> findByTeamInstance_Id(Long teamInstanceId);

    Window<BasketballTeamMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
