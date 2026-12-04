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

public interface ResourceService {

    /** Name used in {@code ResourceNotFoundException}s for resource metadata; also the Cerbos kind. */
    String RESOURCE_NAME = "resource_metadata";

    PresignedUrlResponse requestUpload(RequestUploadRequest request, PlaygroundPrincipal principal);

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
