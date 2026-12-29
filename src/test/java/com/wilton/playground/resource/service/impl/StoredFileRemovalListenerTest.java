package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

import com.wilton.playground.resource.service.S3StorageClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import software.amazon.awssdk.core.exception.SdkClientException;

class StoredFileRemovalListenerTest {

    private static final String KEY = "uploads/secret-storage-key.png";

    @Mock
    private S3StorageClient s3StorageClient;

    private StoredFileRemovalListener listener;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        listener = new StoredFileRemovalListener(s3StorageClient);
    }

    @Test
    void deletesTheObject() {
        listener.onStoredFileRemoved(new StoredFileRemovedEvent(KEY));

        verify(s3StorageClient).deleteObject(KEY);
    }

    @Test
    void unfinishedUpload_isAbortedBeforeTheObjectIsDeleted() {
        listener.onUnfinishedUploadRemoved(new UnfinishedUploadRemovedEvent(KEY, "upload"));

        InOrder inOrder = inOrder(s3StorageClient);
        inOrder.verify(s3StorageClient).abortUploadInParts(KEY, "upload");
        inOrder.verify(s3StorageClient).deleteObject(KEY);
    }

    @Test
    void storageFails_failsWithoutTheKeyOrTheCause() {
        doThrow(SdkClientException.create("no answer for " + KEY))
                .when(s3StorageClient)
                .deleteObject(KEY);

        Throwable thrown = catchThrowable(() -> listener.onStoredFileRemoved(new StoredFileRemovedEvent(KEY)));

        assertThat(thrown)
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage("orphaned_object reason=SdkClientException")
                .hasNoCause()
                .hasNoSuppressedExceptions();
    }
}
