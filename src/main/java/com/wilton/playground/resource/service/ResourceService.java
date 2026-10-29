package com.wilton.playground.resource.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceOwnerType;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import java.time.Instant;
import java.util.Collection;
import org.springframework.data.domain.Window;

/**
 * Manages resource (file) metadata and coordinates with storage for persistence.
 *
 * <p>Upload follows a two-phase flow regardless of storage type:
 * <ol>
 *   <li>{@link #requestUpload} — saves metadata as REQUESTED and (for REMOTE) generates a presigned PUT URL.</li>
 *   <li>{@link #confirmUpload} — verifies the file exists and transitions status to PERMANENT.</li>
 * </ol>
 *
 * <p>For REMOTE storage the client uploads directly to S3 using the presigned URL.
 * For LOCAL storage the presigned URL is {@code null} and the client uploads via a REST multipart endpoint.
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
     * <p>For {@code LOCAL} storage the returned URL is {@code null}; the client should use
     * the REST multipart endpoint instead. The metadata is still saved as {@code REQUESTED}
     * and must be confirmed via {@link #confirmUpload}.
     *
     * @param request   upload details (owner, filename, mime type, size, storage type)
     * @param principal the authenticated user requesting the upload
     * @return presigned URL (null for LOCAL), S3 key, and the resource metadata ID
     */
    PresignedUrlResponse requestUpload(RequestUploadRequest request, PlaygroundPrincipal principal);

    /**
     * Phase 2: confirm that the client has finished uploading the file.
     *
     * <p>Only {@code userProfilePicture} uploads; game and chat resources return not-found.
     * For REMOTE storage, verifies the object exists in S3 via {@code headObject}.
     * For LOCAL storage, verifies the file exists on disk.
     * Transitions the resource status from {@code REQUESTED} to {@code PERMANENT}.
     * Only the user who initiated the upload may confirm it.
     *
     * @param resourceId the ID of the resource metadata created in phase 1
     * @param principal  the authenticated user confirming the upload
     * @return the updated resource metadata
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if no REQUESTED profile-picture
     *         resource of the caller exists with this ID, or its object was never uploaded
     * @throws org.springframework.security.access.AccessDeniedException       if the caller is not the uploader
     */
    ResourceMetadata confirmUpload(Long resourceId, PlaygroundPrincipal principal);

    /**
     * Load and lock a pending (REQUESTED) upload and check that it belongs to the expected context.
     * Must run inside the caller's transaction, which holds the row lock until it ends.
     *
     * <p>Checks, in order: the row exists and is REQUESTED; its owner type is {@code expectedOwnerType};
     * its owner entity is {@code expectedOwnerEntityId} (skipped when that is {@code null}); the caller
     * may {@code confirm} it (only the uploader). Every context failure is the same
     * {@code ResourceNotFoundException} as an unknown id, so a wrong context reveals nothing.
     *
     * @param resourceId            the ID of the resource metadata created in phase 1
     * @param expectedOwnerType     the owner type the confirming path accepts
     * @param expectedOwnerEntityId the owner entity the row must have, or {@code null} to skip that check
     * @param principal             the authenticated user confirming the upload
     * @return the locked, still-REQUESTED resource metadata
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if the row is missing, not
     *         REQUESTED, or in another context
     * @throws org.springframework.security.access.AccessDeniedException       if the caller is not the uploader
     */
    ResourceMetadata lockPendingUpload(
            Long resourceId,
            ResourceOwnerType expectedOwnerType,
            Long expectedOwnerEntityId,
            PlaygroundPrincipal principal);

    /**
     * Verify that a pending upload's object exists, then promote it to PERMANENT, optionally re-linking
     * it to {@code linkOwnerEntityId}. Must run inside the transaction that locked {@code pending} via
     * {@link #lockPendingUpload}; on failure the row stays REQUESTED, so the same id can be retried.
     *
     * @param pending           the row returned by {@link #lockPendingUpload}
     * @param linkOwnerEntityId the new owner entity ID (e.g. a chat message ID), or {@code null} to keep it
     * @return the promoted resource metadata
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if the object was never uploaded
     */
    ResourceMetadata verifyAndPromote(ResourceMetadata pending, Long linkOwnerEntityId);

    /**
     * Generate a presigned GET URL for downloading a PERMANENT resource.
     *
     * <p>For {@code LOCAL} storage, returns a filesystem path instead.
     *
     * @param resourceId the ID of the resource
     * @return the presigned download URL or local path
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if no PERMANENT resource exists with this ID
     */
    String generateDownloadUrl(Long resourceId);

    /**
     * Delete a resource's metadata and its backing file.
     *
     * <p>Only the user who uploaded the resource may delete it.
     *
     * @param resourceId the ID of the resource to delete
     * @param principal  the authenticated user requesting deletion
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if the resource does not exist
     * @throws org.springframework.security.access.AccessDeniedException       if the caller is not the uploader
     */
    void deleteResource(Long resourceId, PlaygroundPrincipal principal);

    /**
     * Return PERMANENT resources belonging to the given owner with pagination.
     *
     * @param ownerType     the type of owner (USER, GAME, CHAT_MESSAGE)
     * @param ownerEntityId the owner's entity ID
     * @param scrollable    pagination parameters
     * @return window of confirmed resources
     */
    Window<ResourceMetadata> getResourcesByOwner(
            ResourceOwnerType ownerType, Long ownerEntityId, Scrollable scrollable);

    /**
     * Return PERMANENT resources belonging to the given owners.
     *
     * @param ownerType      the type of owner (USER, GAME, CHAT_MESSAGE)
     * @param ownerEntityIds the owner IDs to look up
     * @param scrollable     pagination parameters
     * @return window of confirmed resources
     */
    Window<ResourceMetadata> getResourcesByOwners(
            ResourceOwnerType ownerType, Collection<Long> ownerEntityIds, Scrollable scrollable);

    /**
     * Confirm a resource and update its owner entity ID in a single operation.
     *
     * <p>Used by the chat message flow: the resource is initially created with
     * {@code ownerEntityId = chatRoomId}. When the message is sent, this method
     * confirms the resource and links it to the new message ID.
     *
     * @param resourceId    the ID of the resource metadata created in phase 1
     * @param ownerEntityId the new owner entity ID (e.g., the saved message ID)
     * @param principal     the authenticated user confirming the upload
     * @return the updated resource metadata
     */
    ResourceMetadata confirmAndLinkResource(Long resourceId, Long ownerEntityId, PlaygroundPrincipal principal);

    /**
     * Delete REQUESTED resources whose {@code createdDate} is before the given threshold.
     *
     * <p>Called by the stale-resource cleanup job. Deletes both metadata and backing files.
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
