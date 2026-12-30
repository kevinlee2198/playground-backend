package com.wilton.playground.resource.service;

import com.wilton.playground.resource.domain.UploadPurpose;

/**
 * Removes the files of something that is itself being deleted. Apart from {@link ResourceService}, which depends on every
 * {@link UploadTargetGuard} and so cannot be injected into a service that a guard uses.
 */
public interface FileRemoval {

    /**
     * Deletes the metadata of the owner's confirmed files now and the files after the surrounding transaction commits.
     *
     * <p><b>No Cerbos check is performed here.</b> The caller must already have authorized the delete of the owner.
     * Must run inside the caller's transaction, after the owner's row was deleted in the database, so that no upload
     * can be confirmed for it any more.
     */
    void removeAllOf(UploadPurpose purpose, Long ownerEntityId);
}
