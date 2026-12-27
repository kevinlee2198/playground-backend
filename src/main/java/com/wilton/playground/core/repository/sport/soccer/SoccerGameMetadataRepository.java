package com.wilton.playground.core.repository.sport.soccer;

import com.wilton.playground.core.domain.sport.SoccerGameMetadata;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SoccerGameMetadataRepository extends JpaRepository<SoccerGameMetadata, Long> {
    Window<SoccerGameMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
