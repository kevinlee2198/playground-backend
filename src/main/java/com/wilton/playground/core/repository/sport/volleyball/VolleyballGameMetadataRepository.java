package com.wilton.playground.core.repository.sport.volleyball;

import com.wilton.playground.core.domain.sport.VolleyballGameMetadata;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VolleyballGameMetadataRepository extends JpaRepository<VolleyballGameMetadata, Long> {
    Window<VolleyballGameMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
