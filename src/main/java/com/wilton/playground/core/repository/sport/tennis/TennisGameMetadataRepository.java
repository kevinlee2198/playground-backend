package com.wilton.playground.core.repository.sport.tennis;

import com.wilton.playground.core.domain.sport.TennisGameMetadata;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TennisGameMetadataRepository extends JpaRepository<TennisGameMetadata, Long> {
    Window<TennisGameMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
