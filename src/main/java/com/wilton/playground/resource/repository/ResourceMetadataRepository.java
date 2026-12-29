package com.wilton.playground.resource.repository;

import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadPurpose;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.QueryHints;

public interface ResourceMetadataRepository extends JpaRepository<ResourceMetadata, Long> {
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

    List<ResourceMetadata> findByPurposeAndOwnerEntityIdAndResourceStatus(
            UploadPurpose purpose, Long ownerEntityId, ResourceStatus resourceStatus);

    List<ResourceMetadata> findByPurposeAndOwnerEntityIdInAndResourceStatus(
            UploadPurpose purpose, Collection<Long> ownerEntityIds, ResourceStatus resourceStatus);

    Optional<ResourceMetadata> findByIdAndResourceStatus(Long id, ResourceStatus resourceStatus);

    Optional<ResourceMetadata> findByIdAndUser_IdAndResourceStatus(Long id, Long userId, ResourceStatus resourceStatus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ResourceMetadata> findWithLockByIdAndResourceStatus(Long id, ResourceStatus resourceStatus);

    /**
     * Locks each stale row so a confirm cannot promote it between this read and the cleanup's delete, which
     * re-checks only {@code id}. Skips rows another transaction holds, such as a confirm in flight; they are
     * retried next run.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    Window<ResourceMetadata> findWithLockByResourceStatusAndUploadIdIsNullAndCreatedDateBefore(
            ResourceStatus status, Instant threshold, ScrollPosition position, Limit limit, Sort sort);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    List<ResourceMetadata> findWithLockByResourceStatusAndUploadIdIsNotNullAndCreatedDateBefore(
            ResourceStatus status, Instant threshold);

    List<ResourceMetadata> findByResourceStatusAndLastModifiedDateBefore(ResourceStatus status, Instant threshold);
}
