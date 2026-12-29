package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.service.S3StorageClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

@Component
class StoredFileRemovalListener {

    private final S3StorageClient s3StorageClient;

    @Autowired
    StoredFileRemovalListener(S3StorageClient s3StorageClient) {
        this.s3StorageClient = s3StorageClient;
    }

    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    public void onStoredFileRemoved(StoredFileRemovedEvent event) {
        remove(() -> s3StorageClient.deleteObject(event.key()));
    }

    /** Aborts first: the upload may just have been completed, and then the whole file is there to delete. */
    @ApplicationModuleListener(propagation = Propagation.NOT_SUPPORTED)
    public void onUnfinishedUploadRemoved(UnfinishedUploadRemovedEvent event) {
        remove(() -> {
            s3StorageClient.abortUploadInParts(event.key(), event.uploadId());
            s3StorageClient.deleteObject(event.key());
        });
    }

    private static void remove(Runnable removal) {
        try {
            removal.run();
        } catch (RuntimeException e) {
            // Without the cause: Spring logs what a listener throws, and the storage client's message can hold the key.
            throw new IllegalStateException(
                    "orphaned_object reason=" + e.getClass().getSimpleName());
        }
    }
}
