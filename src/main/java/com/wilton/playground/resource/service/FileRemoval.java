package com.wilton.playground.resource.service;

import com.wilton.playground.resource.domain.UploadPurpose;
import java.util.Collection;

/**
 * Removes the files of something that is itself being deleted. Apart from {@link ResourceService}, which depends on every
 * {@link UploadTargetGuard} and so cannot be injected into a service that a guard uses.
 */
public interface FileRemoval {

    /**
     * Deletes the metadata of the owners' confirmed files now and the files after the surrounding transaction commits,
     * except those that {@link HeldFiles} keeps.
     *
     * <p><b>No Cerbos check is performed here.</b> The caller must already have authorized the delete of the owners.
     * Must run inside the caller's transaction, after the owners' rows were deleted in the database, so that no upload
     * can be confirmed for them any more.
     */
    void removeAllOf(UploadPurpose purpose, Collection<Long> ownerEntityIds);
}
