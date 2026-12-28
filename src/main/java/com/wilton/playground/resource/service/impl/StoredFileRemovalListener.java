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
        try {
            s3StorageClient.deleteObject(event.key());
        } catch (RuntimeException e) {
            // Without the cause: Spring logs what a listener throws, and the storage client's message can hold the key.
            throw new IllegalStateException(
                    "orphaned_object reason=" + e.getClass().getSimpleName());
        }
    }
}
