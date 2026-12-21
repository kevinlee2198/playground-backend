package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import com.wilton.playground.resource.service.dto.PresignedUpload;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.resource.service.exception.UploadNotPermittedException;
import com.wilton.playground.resource.service.exception.UploadRateLimitException;
import com.wilton.playground.resource.service.exception.UploadTargetNotFoundException;
import com.wilton.playground.resource.service.exception.UploadTargetUnavailableException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class ResourceServiceImplRequestUploadTest {

    private static final Long TARGET_ID = 7L;
    private static final String MIME = "image/png";
    private static final String UPLOAD_URL = "https://bucket.test/put";
    private static final PresignedUpload UPLOAD = new PresignedUpload(UPLOAD_URL, List.of());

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
    private UploadTargetGuard guard;

    @Mock
    private UploadRateLimiter uploadRateLimiter;

    @Mock
    private UploadVerifier uploadVerifier;

    private ResourceServiceImpl service;
    private PlaygroundPrincipal principal;
    private RequestUploadRequest request;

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
                uploadVerifier);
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
            when(s3StorageClient.presignUpload(anyString(), eq(MIME), eq(1024L)))
                    .thenReturn(UPLOAD);

            PresignedUrlResponse response = service.requestUpload(request, principal);

            assertThat(response.url()).isEqualTo(UPLOAD_URL);
            InOrder inOrder = inOrder(guard, resourceMetadataRepository, s3StorageClient);
            inOrder.verify(guard).check(UploadPurpose.GAME_MEDIA, TARGET_ID, principal);
            inOrder.verify(resourceMetadataRepository).save(any(ResourceMetadata.class));
            inOrder.verify(s3StorageClient).presignUpload(anyString(), eq(MIME), eq(1024L));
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
                    .hasMessage("You don't have permission to change this.");

            assertNothingWritten();
        }

        @Test
        void unavailable_throwsUploadTargetUnavailable_withCode() {
            guardDecides(new UploadTargetDecision.Unavailable("TARGET_READ_ONLY"));

            UploadTargetUnavailableException thrown = catchThrowableOfType(
                    UploadTargetUnavailableException.class, () -> service.requestUpload(request, principal));

            assertThat(thrown).isNotNull();
            assertThat(thrown.getCode()).isEqualTo("TARGET_READ_ONLY");
            assertNothingWritten();
        }
    }

    @Nested
    class RateLimit {

        @Test
        void rateLimit_runsAfterGuardAndPolicy_beforeWrite() {
            guardDecides(new UploadTargetDecision.Allowed());
            when(resourceMetadataRepository.save(any(ResourceMetadata.class))).thenAnswer(inv -> inv.getArgument(0));
            when(s3StorageClient.presignUpload(anyString(), eq(MIME), eq(1024L)))
                    .thenReturn(UPLOAD);

            service.requestUpload(request, principal);

            InOrder inOrder = inOrder(guard, uploadRateLimiter, resourceMetadataRepository, s3StorageClient);
            inOrder.verify(guard).check(UploadPurpose.GAME_MEDIA, TARGET_ID, principal);
            inOrder.verify(uploadRateLimiter).consume(principal.id());
            inOrder.verify(resourceMetadataRepository).save(any(ResourceMetadata.class));
            inOrder.verify(s3StorageClient).presignUpload(anyString(), eq(MIME), eq(1024L));
        }

        @Test
        void guardRefusal_doesNotConsume() {
            guardDecides(new UploadTargetDecision.Denied());

            assertThatThrownBy(() -> service.requestUpload(request, principal))
                    .isInstanceOf(UploadNotPermittedException.class);

            verifyNoInteractions(uploadRateLimiter);
        }

        @Test
        void policyRefusal_doesNotConsume() {
            guardDecides(new UploadTargetDecision.Allowed());
            RequestUploadRequest pdf =
                    new RequestUploadRequest(UploadPurpose.GAME_MEDIA, TARGET_ID, "f.pdf", "application/pdf", 1L);

            assertThatThrownBy(() -> service.requestUpload(pdf, principal)).isInstanceOf(InvalidInputException.class);

            verifyNoInteractions(uploadRateLimiter);
        }

        @Test
        void limitExceeded_writesNothing() {
            guardDecides(new UploadTargetDecision.Allowed());
            doThrow(new UploadRateLimitException(12)).when(uploadRateLimiter).consume(principal.id());

            assertThatThrownBy(() -> service.requestUpload(request, principal))
                    .isInstanceOf(UploadRateLimitException.class);

            assertNothingWritten();
        }
    }

    @Nested
    class DeclaredFile {

        private RequestUploadRequest declared(UploadPurpose purpose, String mime, long size) {
            when(uploadTargetGuards.forPurpose(purpose)).thenReturn(guard);
            when(guard.check(purpose, TARGET_ID, principal)).thenReturn(new UploadTargetDecision.Allowed());
            return new RequestUploadRequest(purpose, TARGET_ID, "f.bin", mime, size);
        }

        private InvalidInputException rejected(RequestUploadRequest declared) {
            InvalidInputException thrown =
                    catchThrowableOfType(InvalidInputException.class, () -> service.requestUpload(declared, principal));
            assertThat(thrown).isNotNull();
            assertNothingWritten();
            return thrown;
        }

        private void assertAccepted(RequestUploadRequest declared) {
            when(resourceMetadataRepository.save(any(ResourceMetadata.class))).thenAnswer(inv -> inv.getArgument(0));
            when(s3StorageClient.presignUpload(anyString(), eq(declared.mimeType()), eq(declared.size())))
                    .thenReturn(UPLOAD);

            PresignedUrlResponse response = service.requestUpload(declared, principal);

            assertThat(response.url()).isEqualTo(UPLOAD_URL);
            verify(resourceMetadataRepository).save(any(ResourceMetadata.class));
        }

        @ParameterizedTest
        @CsvSource({
            "USER_PROFILE_PICTURE, image/jpeg, 5242880",
            "GAME_MEDIA, image/png, 10485760",
            "CHAT_MEDIA, video/mp4, 104857600"
        })
        void sizeAtTheLimit_isAccepted(UploadPurpose purpose, String mime, long size) {
            assertAccepted(declared(purpose, mime, size));
        }

        @ParameterizedTest
        @CsvSource({
            "USER_PROFILE_PICTURE, image/jpeg, 5242881",
            "GAME_MEDIA, image/png, 10485761",
            "CHAT_MEDIA, video/mp4, 104857601"
        })
        void oneByteOverTheLimit_isFileTooLarge(UploadPurpose purpose, String mime, long size) {
            InvalidInputException thrown = rejected(declared(purpose, mime, size));

            assertThat(thrown.getField()).isEqualTo("size");
            assertThat(thrown.getCode()).isEqualTo("FILE_TOO_LARGE");
        }

        @Test
        void videoAsProfilePicture_isUnsupported_notTooLarge() {
            InvalidInputException thrown = rejected(declared(UploadPurpose.USER_PROFILE_PICTURE, "video/mp4", 1L));

            assertThat(thrown.getField()).isEqualTo("mimeType");
            assertThat(thrown.getCode()).isEqualTo("UNSUPPORTED_FILE_TYPE");
        }

        @Test
        void gifAsProfilePicture_isUnsupported() {
            InvalidInputException thrown = rejected(declared(UploadPurpose.USER_PROFILE_PICTURE, "image/gif", 1L));

            assertThat(thrown.getField()).isEqualTo("mimeType");
            assertThat(thrown.getCode()).isEqualTo("UNSUPPORTED_FILE_TYPE");
        }

        @Test
        void gifOnGameMedia_isAccepted() {
            assertAccepted(declared(UploadPurpose.GAME_MEDIA, "image/gif", 1024L));
        }

        @Test
        void guardRefusal_winsOverBadFile() {
            guardDecides(new UploadTargetDecision.NotFound());
            RequestUploadRequest pdf =
                    new RequestUploadRequest(UploadPurpose.GAME_MEDIA, TARGET_ID, "f.pdf", "application/pdf", 1L);

            assertThatThrownBy(() -> service.requestUpload(pdf, principal))
                    .isInstanceOf(UploadTargetNotFoundException.class);
            assertNothingWritten();
        }

        @Test
        void badFile_writesNothing() {
            InvalidInputException thrown = rejected(declared(UploadPurpose.GAME_MEDIA, "application/pdf", 1L));

            assertThat(thrown.getField()).isEqualTo("mimeType");
            assertThat(thrown.getCode()).isEqualTo("UNSUPPORTED_FILE_TYPE");
        }
    }

    @Nested
    class StoredValues {

        private ResourceMetadata upload(String filename, String mime) {
            RequestUploadRequest declared =
                    new RequestUploadRequest(UploadPurpose.GAME_MEDIA, 5L, filename, mime, 1024L);
            when(guard.check(UploadPurpose.GAME_MEDIA, 5L, principal)).thenReturn(new UploadTargetDecision.Allowed());
            when(resourceMetadataRepository.save(any(ResourceMetadata.class))).thenAnswer(inv -> inv.getArgument(0));
            when(s3StorageClient.presignUpload(anyString(), anyString(), eq(1024L)))
                    .thenReturn(UPLOAD);

            service.requestUpload(declared, principal);

            ArgumentCaptor<ResourceMetadata> saved = ArgumentCaptor.forClass(ResourceMetadata.class);
            verify(resourceMetadataRepository).save(saved.capture());
            return saved.getValue();
        }

        @Test
        void key_hasPrefixTargetUuidAndCanonicalExtension_noUserFilename() {
            ResourceMetadata saved = upload("evil/../name.jpeg", "image/jpeg");

            assertThat(saved.getKey()).matches("^game/5/[0-9a-f-]{36}\\.jpg$");
            assertThat(saved.getFilename()).isEqualTo("name.jpeg");
        }

        @Test
        void aliasMime_isStoredAndSignedAsCanonical() {
            ResourceMetadata saved = upload("f.jpg", "image/jpg");

            assertThat(saved.getMimeType()).isEqualTo("image/jpeg");
            verify(s3StorageClient).presignUpload(saved.getKey(), "image/jpeg", 1024L);
        }

        @Test
        void storedMimeAndSignedMime_areCanonical() {
            ResourceMetadata saved = upload("f.png", "image/png");

            assertThat(saved.getMimeType()).isEqualTo("image/png");
            verify(s3StorageClient).presignUpload(saved.getKey(), "image/png", 1024L);
        }
    }
}
