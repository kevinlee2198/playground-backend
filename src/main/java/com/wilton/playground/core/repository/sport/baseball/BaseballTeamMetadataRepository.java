package com.wilton.playground.core.repository.sport.baseball;

import com.wilton.playground.core.domain.sport.BaseballTeamMetadata;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BaseballTeamMetadataRepository extends JpaRepository<BaseballTeamMetadata, Long> {
    Optional<BaseballTeamMetadata> findByTeamInstance_Id(Long teamInstanceId);

    Window<BaseballTeamMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
