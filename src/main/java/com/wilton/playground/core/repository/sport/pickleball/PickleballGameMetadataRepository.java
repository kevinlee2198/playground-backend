package com.wilton.playground.core.repository.sport.pickleball;

import com.wilton.playground.core.domain.sport.PickleballGameMetadata;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PickleballGameMetadataRepository extends JpaRepository<PickleballGameMetadata, Long> {
    Window<PickleballGameMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
