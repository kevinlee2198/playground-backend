package com.wilton.playground.common.file.repository;

import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.common.file.domain.ResourceOwnerType;
import com.wilton.playground.common.file.domain.ResourceStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ResourceMetadataRepository
        extends JpaRepository<ResourceMetadata, Long>, JpaSpecificationExecutor<ResourceMetadata> {
    Window<ResourceMetadata> findByOwnerTypeAndOwnerEntityIdAndResourceStatus(
            ResourceOwnerType ownerType,
            String ownerEntityId,
            ResourceStatus resourceStatus,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<ResourceMetadata> findByOwnerTypeAndOwnerEntityIdInAndResourceStatus(
            ResourceOwnerType ownerType,
            Collection<String> ownerEntityIds,
            ResourceStatus resourceStatus,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Optional<ResourceMetadata> findByIdAndResourceStatus(Long id, ResourceStatus resourceStatus);

    Window<ResourceMetadata> findByResourceStatusAndCreatedDateBefore(
            ResourceStatus status, Instant threshold, ScrollPosition position, Limit limit, Sort sort);
}
