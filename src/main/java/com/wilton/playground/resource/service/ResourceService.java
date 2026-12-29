package com.wilton.playground.resource.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.resource.service.dto.VideoUpload;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface ResourceService {

    PresignedUrlResponse requestUpload(RequestUploadRequest request, PlaygroundPrincipal principal);

    /**
     * Opens an upload in parts for a video. Asks storage, so this must not run inside a transaction. The video is
     * confirmed or sent in a chat like any other upload; its file already lies where download links point.
     */
    VideoUpload requestVideoUpload(RequestUploadRequest request, PlaygroundPrincipal principal);

    /**
     * The caller's own unfinished upload in parts, with the parts that arrived. Empty as well when it was completed but
     * not confirmed, and when the caller may not upload to its target now. Asks storage, so this must not run inside a
     * transaction.
     */
    Optional<VideoUpload> findVideoUpload(Long resourceId, PlaygroundPrincipal principal);

    /**
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if this is not an unfinished upload in
     *         parts of the caller, or the caller may not upload to its target now
     * @throws InputNotAcceptedException if the video has no such part
     */
    String signVideoPart(Long resourceId, int partNumber, PlaygroundPrincipal principal);

    /**
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if this is not an unfinished upload in
     *         parts of the caller, or the caller may not upload to its target now
     */
    String signVideoCompletion(Long resourceId, PlaygroundPrincipal principal);

    /**
     * Makes the file of a pending upload fit to be shown: verifies the bytes that arrived, takes everything out of a
     * photo that is not needed to draw it, and stores the result where download links point. A video is stored as it
     * was sent. The row stays REQUESTED: hand the result to the confirming call that promotes it.
     *
     * <p>The file is transferred here, so this must not run inside a transaction. Every caller confirms the same way:
     * look for what an earlier confirm of the same person made, then this, then one transaction, and if either fails
     * look once more, because the same confirm sent twice may have finished meanwhile. Cleaning the same upload again
     * gives the same result, without another transfer once the result is stored.
     *
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if the row is missing, not REQUESTED,
     *         the caller is not the uploader, or may not upload to its target now
     * @throws UploadNotArrivedException if nothing has arrived yet
     * @throws InputNotAcceptedException if the bytes are not an allowed format of the declared kind, or a photo that
     *         cannot be cleaned (the file is deleted)
     */
    CleanUpload cleanUpload(Long resourceId, PlaygroundPrincipal principal);

    ResourceMetadata confirmUpload(CleanUpload upload, PlaygroundPrincipal principal);

    Optional<ResourceMetadata> findConfirmedUpload(Long resourceId, PlaygroundPrincipal principal);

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
     * Promote a pending upload to PERMANENT, optionally re-linking it to {@code linkOwnerEntityId}. The stored type
     * and size replace the declared ones. The file as it was sent is deleted after commit. Must run inside the
     * transaction that locked {@code pending} via {@link #lockPendingUpload}.
     *
     * <p>For a {@link UploadPurpose#single() single-file} purpose, the owner's current file is replaced: its row is
     * deleted under the owner's slot lock, and its object after commit.
     *
     * @param pending           the row returned by {@link #lockPendingUpload}
     * @param upload            what {@link #cleanUpload} returned for this upload
     * @param linkOwnerEntityId the new owner entity ID (e.g. a chat message ID), or {@code null} to keep it
     * @return the promoted resource metadata
     */
    ResourceMetadata promote(ResourceMetadata pending, CleanUpload upload, Long linkOwnerEntityId);

    /**
     * Generate a presigned GET URL for downloading a PERMANENT resource.
     *
     * @param resourceId the ID of the resource
     * @return the presigned download URL
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if no PERMANENT resource exists with this ID
     */
    String generateDownloadUrl(Long resourceId);

    /**
     * Deletes a confirmed file of a generically confirmed purpose, or stops the caller's own unfinished upload in parts
     * and throws away what was sent. The latter needs no right on the target, which the caller may have lost.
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

    /** Uploads in parts are left alone: they may take days, see {@link #removeUnfinishedVideoUploads}. */
    int cleanupStaleResources(Instant threshold);

    /** Removes every upload in parts begun before {@code threshold} and not confirmed, with what storage has of it. */
    int removeUnfinishedVideoUploads(Instant threshold);

    /**
     * Clears storage once more of every upload in parts removed before {@code threshold}, and forgets it. Storage may
     * have been putting the parts together while the upload was removed, and the file then appears afterwards.
     */
    int forgetRemovedVideoUploads(Instant threshold);
}
