package com.wilton.playground.core.repository;

import com.wilton.playground.core.domain.BaseballGameMetadata;
import java.util.Collection;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BaseballGameMetadataRepository extends JpaRepository<BaseballGameMetadata, Long> {
    Window<BaseballGameMetadata> findByIdIn(Collection<Long> ids, ScrollPosition position, Limit limit, Sort sort);
}
