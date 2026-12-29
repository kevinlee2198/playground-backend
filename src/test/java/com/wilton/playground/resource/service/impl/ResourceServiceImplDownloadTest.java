package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

class ResourceServiceImplDownloadTest {

    private static final Long RESOURCE_ID = 10L;
    private static final String KEY = "uploads/secret-storage-key.png";

    @Mock
    private ResourceMetadataRepository resourceMetadataRepository;

    @Mock
    private AdvisoryLock advisoryLock;

    @Mock
    private S3StorageClient s3StorageClient;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private UploadTargetGuards uploadTargetGuards;

    @Mock
    private UploadRateLimiter uploadRateLimiter;

    @Mock
    private UploadVerifier uploadVerifier;

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private ResourceServiceImpl service;
    private ResourceMetadata row;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new ResourceServiceImpl(
                resourceMetadataRepository,
                advisoryLock,
                s3StorageClient,
                playgroundUserRepository,
                permissionService,
                uploadTargetGuards,
                uploadRateLimiter,
                uploadVerifier,
                applicationEventPublisher,
                mock(PlatformTransactionManager.class));
        row = new ResourceMetadata();
        row.setId(RESOURCE_ID);
        row.setKey(KEY);
        row.setFilename("résumé.png");
        row.setMimeType("image/png");
        when(resourceMetadataRepository.findByIdAndResourceStatus(RESOURCE_ID, ResourceStatus.PERMANENT))
                .thenReturn(Optional.of(row));
    }

    @Test
    void generateDownloadUrl_passesStoredTypeAndInlineDisposition() {
        when(s3StorageClient.generatePresignedDownloadUrl(
                        KEY, "image/png", "inline; filename=\"r_sum_.png\"; filename*=UTF-8''r%C3%A9sum%C3%A9.png"))
                .thenReturn("https://signed.test/get");

        String url = service.generateDownloadUrl(RESOURCE_ID);

        assertThat(url).isEqualTo("https://signed.test/get");
        verify(s3StorageClient)
                .generatePresignedDownloadUrl(
                        KEY, "image/png", "inline; filename=\"r_sum_.png\"; filename*=UTF-8''r%C3%A9sum%C3%A9.png");
    }

    @Test
    void generateDownloadUrl_nonCanonicalStoredType_isServedAsTheCanonicalType() {
        row.setMimeType("image/jpg");

        service.generateDownloadUrl(RESOURCE_ID);

        verify(s3StorageClient).generatePresignedDownloadUrl(eq(KEY), eq("image/jpeg"), anyString());
    }

    @Test
    void generateDownloadUrl_unparseableStoredType_throwsIllegalState_namingNothingStored() {
        row.setMimeType("image/svg+xml");

        assertThatThrownBy(() -> service.generateDownloadUrl(RESOURCE_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Stored resource has a non-canonical MIME type");
    }
}
