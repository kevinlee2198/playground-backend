package com.wilton.playground.common.file.service;

import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.common.file.domain.ResourceOwnerType;
import com.wilton.playground.common.file.service.dto.PresignedUrlResponse;
import com.wilton.playground.common.file.service.dto.RequestUploadRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.time.Instant;
import java.util.List;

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
     * <p>For REMOTE storage, verifies the object exists in S3 via {@code headObject}.
     * For LOCAL storage, verifies the file exists on disk.
     * Transitions the resource status from {@code REQUESTED} to {@code PERMANENT}.
     * Only the user who initiated the upload may confirm it.
     *
     * @param resourceId the ID of the resource metadata created in phase 1
     * @param principal  the authenticated user confirming the upload
     * @return the updated resource metadata
     * @throws com.wilton.playground.common.exception.ResourceNotFoundException if no REQUESTED resource exists with this ID
     * @throws org.springframework.security.access.AccessDeniedException       if the caller is not the uploader
     */
    ResourceMetadata confirmUpload(Long resourceId, PlaygroundPrincipal principal);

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
     * Return all PERMANENT resources belonging to the given owner.
     *
     * @param ownerType     the type of owner (USER, GAME, CHAT_MESSAGE)
     * @param ownerEntityId the owner's ID (user sub or entity ID as string)
     * @return list of confirmed resources; empty if none found
     */
    List<ResourceMetadata> getResourcesByOwner(ResourceOwnerType ownerType, String ownerEntityId);

    /**
     * Delete REQUESTED resources whose {@code createdDate} is before the given threshold.
     *
     * <p>Called by the stale-resource cleanup job. Deletes both metadata and backing files.
     *
     * @param threshold resources created before this instant are considered stale
     * @return the number of deleted rows
     */
    int cleanupStaleResources(Instant threshold);
}
