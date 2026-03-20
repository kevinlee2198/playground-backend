package com.wilton.playground.core.repository.sport.basketball;

import com.wilton.playground.core.domain.sport.BasketballGameMetadata;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BasketballGameMetadataRepository extends JpaRepository<BasketballGameMetadata, Long> {
    Window<BasketballGameMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
