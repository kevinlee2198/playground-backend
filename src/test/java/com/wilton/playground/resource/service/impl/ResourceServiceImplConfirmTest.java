package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.security.access.AccessDeniedException;

class ResourceServiceImplConfirmTest {

    private static final Long RESOURCE_ID = 10L;
    private static final String KEY = "uploads/f.bin";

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
    private UploadRateLimiter uploadRateLimiter;

    private ResourceServiceImpl service;
    private PlaygroundPrincipal principal;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new ResourceServiceImpl(
                resourceMetadataRepository,
                s3StorageClient,
                playgroundUserRepository,
                permissionService,
                uploadTargetGuards,
                uploadRateLimiter);
        principal = TestConstants.principal(1L);
        allowConfirm(true);
        when(resourceMetadataRepository.save(any(ResourceMetadata.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private void allowConfirm(boolean allowed) {
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.CONFIRM, allowed));
    }

    private ResourceMetadata requestedRow(UploadPurpose purpose, Long ownerEntityId) {
        ResourceMetadata row = new ResourceMetadata();
        row.setId(RESOURCE_ID);
        row.setPurpose(purpose);
        row.setOwnerEntityId(ownerEntityId);
        row.setKey(KEY);
        row.setResourceStatus(ResourceStatus.REQUESTED);
        row.setCreatedBy(principal.id());
        when(resourceMetadataRepository.findWithLockByIdAndResourceStatus(RESOURCE_ID, ResourceStatus.REQUESTED))
                .thenReturn(Optional.of(row));
        return row;
    }

    private static void assertNotFound(Throwable thrown, Long id) {
        assertThat(thrown).isInstanceOf(ResourceNotFoundException.class);
        ResourceNotFoundException e = (ResourceNotFoundException) thrown;
        assertThat(e.getResourceName()).isEqualTo(ResourceService.RESOURCE_NAME).isEqualTo("resource_metadata");
        assertThat(e.getFieldName()).isEqualTo("id");
        assertThat(e.getFieldValue()).isEqualTo(id);
    }

    @Nested
    class LockPendingUpload {

        @Test
        void usesLockingFinder() {
            requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());

            service.lockPendingUpload(RESOURCE_ID, UploadPurpose.USER_PROFILE_PICTURE, principal.id(), principal);

            verify(resourceMetadataRepository).findWithLockByIdAndResourceStatus(RESOURCE_ID, ResourceStatus.REQUESTED);
            verify(resourceMetadataRepository, never()).findByIdAndResourceStatus(any(), any());
        }

        @Test
        void noRequestedRow_throwsNotFound() {
            when(resourceMetadataRepository.findWithLockByIdAndResourceStatus(RESOURCE_ID, ResourceStatus.REQUESTED))
                    .thenReturn(Optional.empty());

            Throwable thrown = catchThrowable(() -> service.lockPendingUpload(
                    RESOURCE_ID, UploadPurpose.USER_PROFILE_PICTURE, principal.id(), principal));

            assertNotFound(thrown, RESOURCE_ID);
        }

        @Test
        void wrongPurpose_throwsNotFound_beforeUploaderCheck() {
            requestedRow(UploadPurpose.GAME_MEDIA, principal.id());

            Throwable thrown = catchThrowable(() -> service.lockPendingUpload(
                    RESOURCE_ID, UploadPurpose.USER_PROFILE_PICTURE, principal.id(), principal));

            assertNotFound(thrown, RESOURCE_ID);
            verifyNoInteractions(permissionService);
        }

        @Test
        void wrongOwnerEntity_throwsNotFound() {
            requestedRow(UploadPurpose.CHAT_MEDIA, 7L);

            Throwable thrown = catchThrowable(
                    () -> service.lockPendingUpload(RESOURCE_ID, UploadPurpose.CHAT_MEDIA, 8L, principal));

            assertNotFound(thrown, RESOURCE_ID);
            verifyNoInteractions(permissionService);
        }

        @Test
        void nullExpectedOwnerEntity_skipsEntityCheck() {
            ResourceMetadata row = requestedRow(UploadPurpose.GAME_MEDIA, 5L);

            ResourceMetadata result = service.lockPendingUpload(RESOURCE_ID, UploadPurpose.GAME_MEDIA, null, principal);

            assertThat(result).isSameAs(row);
        }

        @Test
        void notUploader_throwsAccessDenied() {
            requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            allowConfirm(false);

            assertThatThrownBy(() -> service.lockPendingUpload(
                            RESOURCE_ID, UploadPurpose.USER_PROFILE_PICTURE, principal.id(), principal))
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Nested
    class VerifyAndPromote {

        @Test
        void objectMissing_throwsNotFound_statusUnchanged() {
            ResourceMetadata row = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            when(s3StorageClient.objectExists(KEY)).thenReturn(false);

            Throwable thrown = catchThrowable(() -> service.verifyAndPromote(row, null));

            assertNotFound(thrown, RESOURCE_ID);
            assertThat(row.getResourceStatus()).isEqualTo(ResourceStatus.REQUESTED);
            verify(resourceMetadataRepository, never()).save(any());
        }

        @Test
        void objectPresent_setsPermanent_keepsOwnerWhenLinkNull() {
            ResourceMetadata row = requestedRow(UploadPurpose.GAME_MEDIA, 5L);
            when(s3StorageClient.objectExists(KEY)).thenReturn(true);

            ResourceMetadata result = service.verifyAndPromote(row, null);

            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            assertThat(result.getOwnerEntityId()).isEqualTo(5L);
            verify(resourceMetadataRepository).save(row);
        }

        @Test
        void linkOwnerEntityId_overwritesOwnerEntity() {
            ResourceMetadata row = requestedRow(UploadPurpose.CHAT_MEDIA, 7L);
            when(s3StorageClient.objectExists(KEY)).thenReturn(true);

            ResourceMetadata result = service.verifyAndPromote(row, 99L);

            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            assertThat(result.getOwnerEntityId()).isEqualTo(99L);
        }
    }

    @Nested
    class ConfirmUpload {

        @Test
        void gameRow_throwsNotFound() {
            requestedRow(UploadPurpose.GAME_MEDIA, 5L);

            Throwable thrown = catchThrowable(() -> service.confirmUpload(RESOURCE_ID, principal));

            assertNotFound(thrown, RESOURCE_ID);
            verify(s3StorageClient, never()).objectExists(anyString());
            verify(resourceMetadataRepository, never()).save(any());
        }

        @Test
        void ownProfilePicture_promotes() {
            requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            when(s3StorageClient.objectExists(KEY)).thenReturn(true);

            ResourceMetadata result = service.confirmUpload(RESOURCE_ID, principal);

            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            assertThat(result.getOwnerEntityId()).isEqualTo(principal.id());
        }
    }
}
