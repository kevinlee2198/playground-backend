package com.wilton.playground.core.repository.sport.football;

import com.wilton.playground.core.domain.sport.FootballGameMetadata;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FootballGameMetadataRepository extends JpaRepository<FootballGameMetadata, Long> {
    Window<FootballGameMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
