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
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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

    List<ResourceMetadata> findByPurposeAndOwnerEntityIdAndResourceStatus(
            UploadPurpose purpose, Long ownerEntityId, ResourceStatus resourceStatus);

    List<ResourceMetadata> findByPurposeAndOwnerEntityIdInAndResourceStatus(
            UploadPurpose purpose, Collection<Long> ownerEntityIds, ResourceStatus resourceStatus);

    /**
     * Serializes single-purpose replaces per owner; the lock is held until the transaction ends. Requires READ
     * COMMITTED: the read after this lock must see the previous holder's commit. Collisions only add waiting.
     *
     * <p>Taken by replace-on-confirm (after the pending row's lock) and by deleteResource (before the current
     * row's). Never take a pending row's lock after this lock: a pending-row delete under the slot deadlocks
     * against its confirm (D8).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(:slotKey, 0))", nativeQuery = true)
    Integer lockOwnerSlot(@Param("slotKey") String slotKey);

    Optional<ResourceMetadata> findByIdAndResourceStatus(Long id, ResourceStatus resourceStatus);

    /**
     * Like {@link #findByIdAndResourceStatus} but takes a {@code PESSIMISTIC_WRITE} row lock, so concurrent
     * confirms of the same pending upload serialize and the loser sees the row already promoted.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ResourceMetadata> findWithLockByIdAndResourceStatus(Long id, ResourceStatus resourceStatus);

    /**
     * Locks each stale row so a confirm cannot promote it between this read and the cleanup's delete, which
     * re-checks only {@code id}. Skips rows another transaction holds, such as a confirm in flight; they are
     * retried next run.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    Window<ResourceMetadata> findWithLockByResourceStatusAndCreatedDateBefore(
            ResourceStatus status, Instant threshold, ScrollPosition position, Limit limit, Sort sort);
}
