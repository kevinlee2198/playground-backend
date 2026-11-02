package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.resource.service.exception.UploadNotPermittedException;
import com.wilton.playground.resource.service.exception.UploadTargetNotFoundException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class ResourceServiceImplRequestUploadTest {

    private static final Long TARGET_ID = 7L;
    private static final String MIME = "image/png";
    private static final String UPLOAD_URL = "https://bucket.test/put";

    @Mock
    private ResourceMetadataRepository resourceMetadataRepository;

    @Mock
    private S3StorageClient s3StorageClient;

    @Mock
    private PlaygroundUserRepository playgroundUserRepository;

    @Mock
    private PermissionService permissionService;

    @Mock
    private UploadTargetGuards uploadTargetGuards;

    @Mock
    private UploadTargetGuard guard;

    private ResourceServiceImpl service;
    private PlaygroundPrincipal principal;
    private RequestUploadRequest request;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new ResourceServiceImpl(
                resourceMetadataRepository,
                s3StorageClient,
                playgroundUserRepository,
                permissionService,
                uploadTargetGuards);
        principal = TestConstants.principal(1L);
        request = new RequestUploadRequest(UploadPurpose.GAME_MEDIA, TARGET_ID, "f.png", MIME, 1024L);
        when(uploadTargetGuards.forPurpose(UploadPurpose.GAME_MEDIA)).thenReturn(guard);
    }

    private void guardDecides(UploadTargetDecision decision) {
        when(guard.check(UploadPurpose.GAME_MEDIA, TARGET_ID, principal)).thenReturn(decision);
    }

    private void assertNothingWritten() {
        verify(resourceMetadataRepository, never()).save(any());
        verifyNoInteractions(s3StorageClient);
    }

    @Nested
    class TargetGuard {

        @Test
        void guardRunsBeforeAnyWrite() {
            guardDecides(new UploadTargetDecision.Allowed());
            when(resourceMetadataRepository.save(any(ResourceMetadata.class))).thenAnswer(inv -> inv.getArgument(0));
            when(s3StorageClient.generatePresignedUploadUrl(anyString(), eq(MIME)))
                    .thenReturn(UPLOAD_URL);

            PresignedUrlResponse response = service.requestUpload(request, principal);

            assertThat(response.url()).isEqualTo(UPLOAD_URL);
            InOrder inOrder = inOrder(guard, resourceMetadataRepository, s3StorageClient);
            inOrder.verify(guard).check(UploadPurpose.GAME_MEDIA, TARGET_ID, principal);
            inOrder.verify(resourceMetadataRepository).save(any(ResourceMetadata.class));
            inOrder.verify(s3StorageClient).generatePresignedUploadUrl(anyString(), eq(MIME));
        }

        @Test
        void notFound_throwsTargetNotFound_noWrite() {
            guardDecides(new UploadTargetDecision.NotFound());

            UploadTargetNotFoundException thrown = catchThrowableOfType(
                    UploadTargetNotFoundException.class, () -> service.requestUpload(request, principal));

            assertThat(thrown).hasMessage("Upload target not found");
            assertThat(thrown.getTargetId()).isEqualTo(TARGET_ID);
            assertNothingWritten();
        }

        @Test
        void denied_throwsNotPermitted_noWrite() {
            guardDecides(new UploadTargetDecision.Denied());

            assertThatThrownBy(() -> service.requestUpload(request, principal))
                    .isInstanceOf(UploadNotPermittedException.class)
                    .hasMessage("You cannot upload to this target");

            assertNothingWritten();
        }

        @Test
        void unavailable_throwsInvalidInput_withNullField() {
            guardDecides(new UploadTargetDecision.Unavailable("TARGET_READ_ONLY"));

            InvalidInputException thrown =
                    catchThrowableOfType(InvalidInputException.class, () -> service.requestUpload(request, principal));

            assertThat(thrown).isNotNull();
            assertThat(thrown.getField()).isNull();
            assertThat(thrown.getCode()).isEqualTo("TARGET_READ_ONLY");
            assertNothingWritten();
        }
    }
}
