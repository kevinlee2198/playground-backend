package com.wilton.playground.resource.repository;

import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadPurpose;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;

public interface ResourceMetadataRepository
        extends JpaRepository<ResourceMetadata, Long>, JpaSpecificationExecutor<ResourceMetadata> {
    Window<ResourceMetadata> findByPurposeAndOwnerEntityIdAndResourceStatus(
            UploadPurpose purpose,
            Long ownerEntityId,
            ResourceStatus resourceStatus,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Window<ResourceMetadata> findByPurposeAndOwnerEntityIdInAndResourceStatus(
            UploadPurpose purpose,
            Collection<Long> ownerEntityIds,
            ResourceStatus resourceStatus,
            ScrollPosition position,
            Limit limit,
            Sort sort);

    Optional<ResourceMetadata> findByIdAndResourceStatus(Long id, ResourceStatus resourceStatus);

    /**
     * Like {@link #findByIdAndResourceStatus} but takes a {@code PESSIMISTIC_WRITE} row lock, so concurrent
     * confirms of the same pending upload serialize and the loser sees the row already promoted.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ResourceMetadata> findWithLockByIdAndResourceStatus(Long id, ResourceStatus resourceStatus);

    /**
     * Locks each stale row so a confirm cannot promote it between this read and the cleanup's delete, which
     * re-checks only {@code id}. A waiter re-evaluates {@code resource_status} and skips promoted rows.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Window<ResourceMetadata> findWithLockByResourceStatusAndCreatedDateBefore(
            ResourceStatus status, Instant threshold, ScrollPosition position, Limit limit, Sort sort);
}
