package com.wilton.playground.resource.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import org.springframework.data.domain.Window;

/**
 * Manages resource (file) metadata and coordinates with storage for persistence.
 *
 * <p>Upload follows a two-phase flow:
 * <ol>
 *   <li>{@link #requestUpload} — saves metadata as REQUESTED and generates a presigned PUT URL.</li>
 *   <li>{@link #confirmUpload} — verifies the file exists and transitions status to PERMANENT.</li>
 * </ol>
 *
 * <p>The client uploads directly to S3 using the presigned URL.
 *
 * <p>Stale REQUESTED resources (uploads that were never confirmed) are cleaned up by
 * {@link #cleanupStaleResources}, which is invoked by a scheduled job.
 */
public interface ResourceService {

    /** Name used in {@code ResourceNotFoundException}s for resource metadata; also the Cerbos kind. */
    String RESOURCE_NAME = "resource_metadata";

    /**
     * Phase 1: save resource metadata as REQUESTED and generate a presigned PUT URL.
     *
     * <p>Checks, in order: the purpose's target guard (the target exists and the caller may upload to it, and
     * it is accepting media), the declared file type and size, then the per-user rate limit, so a rejected
     * request does not consume the limit. A stranger gets the same answer for a missing target as for one
     * they cannot see.
     *
     * @param request   upload details (purpose, target, filename, mime type, size)
     * @param principal the authenticated user requesting the upload
     * @return presigned URL, S3 key, and the resource metadata ID
     * @throws com.wilton.playground.resource.service.exception.UploadTargetNotFoundException if the target does
     *         not exist or the caller may not know of it
     * @throws com.wilton.playground.resource.service.exception.UploadNotPermittedException if the caller can see
     *         the target but may not upload to it
     * @throws com.wilton.playground.resource.service.exception.UploadTargetUnavailableException if the target is
     *         not accepting media
     * @throws com.wilton.playground.common.exception.InvalidInputException if the declared type is not allowed
     *         ({@code mimeType}) or too large ({@code size})
     * @throws com.wilton.playground.resource.service.exception.UploadRateLimitException if the caller has
     *         requested too many uploads recently
     */
    PresignedUrlResponse requestUpload(RequestUploadRequest request, PlaygroundPrincipal principal);

    /**
     * Phase 2: confirm that the client has finished uploading the file.
     *
     * <p>Serves every purpose that is confirmed generically (profile picture and the logos); game and chat
     * resources return not-found. Checks, in order: the pending row is locked and is of such a purpose; the
     * caller is the uploader; the purpose's target guard re-checks the row's target, as {@code requestUpload}
     * did; then the stored bytes are verified (see {@link #verifyAndPromote}) and the status goes from
     * {@code REQUESTED} to {@code PERMANENT}, replacing the owner's current file of a single-file purpose.
     * The guard runs before any storage call.
     *
     * @param resourceId the ID of the resource metadata created in phase 1
     * @param principal  the authenticated user confirming the upload
     * @return the updated resource metadata
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if no REQUESTED resource of a
     *         generically confirmed purpose exists with this ID, or the caller is not the uploader
     * @throws com.wilton.playground.resource.service.exception.UploadTargetNotFoundException if the target
     *         no longer exists or the caller may no longer know of it
     * @throws com.wilton.playground.resource.service.exception.UploadNotPermittedException if the caller can see
     *         the target but may no longer change it
     * @throws com.wilton.playground.resource.service.exception.UploadTargetUnavailableException if the target
     *         is no longer accepting changes (for example archived)
     * @throws UploadRejectedException if nothing is stored yet ({@code NOT_UPLOADED}) or the stored bytes are
     *         not an allowed format of the declared kind ({@code CONTENT_MISMATCH}); the row stays REQUESTED
     */
    ResourceMetadata confirmUpload(Long resourceId, PlaygroundPrincipal principal);

    /**
     * Load and lock a pending (REQUESTED) upload and check that it belongs to the expected context.
     * Must run inside the caller's transaction, which holds the row lock until it ends.
     *
     * <p>Checks, in order: the row exists and is REQUESTED; its purpose is {@code expectedPurpose};
     * its owner entity is {@code expectedOwnerEntityId} (skipped when that is {@code null}); the caller
     * may {@code confirm} it (only the uploader). Every context failure, and a non-uploader, is the same
     * {@code ResourceNotFoundException} as an unknown id, so a wrong context or someone else's upload
     * reveals nothing.
     *
     * @param resourceId            the ID of the resource metadata created in phase 1
     * @param expectedPurpose       the purpose the confirming path accepts
     * @param expectedOwnerEntityId the owner entity the row must have, or {@code null} to skip that check
     * @param principal             the authenticated user confirming the upload
     * @return the locked, still-REQUESTED resource metadata
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if the row is missing, not
     *         REQUESTED, in another context, or the caller is not the uploader
     */
    ResourceMetadata lockPendingUpload(
            Long resourceId, UploadPurpose expectedPurpose, Long expectedOwnerEntityId, PlaygroundPrincipal principal);

    /**
     * Verify the bytes S3 stored for a pending upload, then promote it to PERMANENT, optionally re-linking
     * it to {@code linkOwnerEntityId}. The stored type and size replace the declared ones, and the display
     * filename takes the detected extension when the detected format differs from the declared one. Must run
     * inside the transaction that locked {@code pending} via {@link #lockPendingUpload}; on failure the row
     * stays REQUESTED.
     *
     * <p>For a {@link UploadPurpose#single() single-file} purpose, the owner's current file is replaced: its row is
     * deleted under the owner's slot lock, and its object after commit.
     *
     * @param pending           the row returned by {@link #lockPendingUpload}
     * @param linkOwnerEntityId the new owner entity ID (e.g. a chat message ID), or {@code null} to keep it
     * @return the promoted resource metadata
     * @throws UploadRejectedException if nothing is stored yet ({@code NOT_UPLOADED}) or the stored bytes are
     *         not an allowed format of the declared kind ({@code CONTENT_MISMATCH}, the object is deleted)
     */
    ResourceMetadata verifyAndPromote(ResourceMetadata pending, Long linkOwnerEntityId);

    /**
     * Generate a presigned GET URL for downloading a PERMANENT resource.
     *
     * @param resourceId the ID of the resource
     * @return the presigned download URL
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if no PERMANENT resource exists with this ID
     */
    String generateDownloadUrl(Long resourceId);

    /**
     * Delete a confirmed resource's metadata now and its backing file after commit.
     *
     * <p>Only confirmed (PERMANENT) rows of {@link UploadPurpose#confirmedGenerically() generically confirmed}
     * purposes. A pending row cannot be deleted safely: with the owner slot, the delete would deadlock against its
     * confirm; without it, it would delete the file that confirm just promoted, leaving the owner no current file.
     * Game and chat media are removed through their owning module, so their ids are reported as not found.
     *
     * <p>Authorized by the purpose's upload guard on the row's owner: a logo by any holder of its owner's
     * {@code *:update}, an archived owner's included; a profile picture by its owner. Cerbos
     * {@code resource_metadata:delete} is not consulted, so no {@code AccessDeniedException} is thrown. For a
     * {@link UploadPurpose#single() single-file} purpose the owner's slot is taken first, so a concurrent replace
     * either completes before the delete (which then reports not found) or finds no current file.
     *
     * @param resourceId the ID of the resource to delete
     * @param principal  the authenticated user requesting deletion
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if the resource is unknown, pending,
     *         game or chat media, or its owner is not readable by the caller
     * @throws com.wilton.playground.resource.service.exception.UploadNotPermittedException if the owner is readable
     *         but the caller may not change its file
     */
    void deleteResource(Long resourceId, PlaygroundPrincipal principal);

    /**
     * Delete a resource's metadata now and its backing file after the surrounding transaction commits.
     *
     * <p><b>No Cerbos check is performed here.</b> The caller must already have authorized the delete
     * through its own resource (e.g. {@code game_media:delete}); only the owning module's delete path
     * may call this. Must run inside the caller's transaction.
     *
     * <p>Multi-file purposes only: single-purpose files are removed through {@link #deleteResource} under the owner
     * slot.
     *
     * @param resourceId the ID of the resource to delete
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if the resource does not exist
     */
    void deleteForOwningModule(Long resourceId);

    /**
     * Return PERMANENT resources belonging to the given owner with pagination.
     *
     * @param purpose       the upload purpose
     * @param ownerEntityId the owner's entity ID
     * @param scrollable    pagination parameters
     * @return window of confirmed resources
     */
    Window<ResourceMetadata> getResourcesByOwner(UploadPurpose purpose, Long ownerEntityId, Scrollable scrollable);

    /**
     * Return PERMANENT resources belonging to the given owners.
     *
     * @param purpose        the upload purpose
     * @param ownerEntityIds the owner IDs to look up
     * @param scrollable     pagination parameters
     * @return window of confirmed resources
     */
    Window<ResourceMetadata> getResourcesByOwners(
            UploadPurpose purpose, Collection<Long> ownerEntityIds, Scrollable scrollable);

    /**
     * Return each owner's current (PERMANENT) file of a single-file purpose, keyed by owner ID. Owners without one
     * are absent from the map.
     *
     * @param purpose        a purpose for which {@link UploadPurpose#single()} holds
     * @param ownerEntityIds the owner IDs to look up
     * @return the current file per owner; empty, without a query, when {@code ownerEntityIds} is empty
     * @throws IllegalArgumentException if {@code purpose} allows more than one file per owner
     */
    Map<Long, ResourceMetadata> getCurrentByOwners(UploadPurpose purpose, Collection<Long> ownerEntityIds);

    /**
     * Delete REQUESTED resources whose {@code createdDate} is before the given threshold.
     *
     * <p>Called by the stale-resource cleanup job. Deletes both metadata and backing files, in batches of 1,000
     * that each lock their rows, so a row confirmed in the meantime is not deleted. Locked rows are skipped. Rows
     * whose object S3 failed to delete are kept and retried next run; a kept row stays confirmable.
     *
     * <p>The whole run is a single transaction. If it fails part-way, every row delete rolls back, but the S3
     * deletes of batches that already ran stand: those rows are left pointing at missing objects until the next
     * run deletes them.
     *
     * @param threshold resources created before this instant are considered stale
     * @return the number of deleted rows
     */
    int cleanupStaleResources(Instant threshold);

    /**
     * Return PERMANENT game media resources, filtered by Cerbos PlanResources to exclude content
     * uploaded by users that the principal has blocked.
     *
     * @param gameId             the game whose media to fetch
     * @param scrollable         pagination parameters
     * @param principal          the authenticated user (may be null for anonymous access)
     * @param blockedUserContext the blocked-user context for the current request
     * @return window of visible resources
     */
    Window<ResourceMetadata> getGameMedia(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext);
}
