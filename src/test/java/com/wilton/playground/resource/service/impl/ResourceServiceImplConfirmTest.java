package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.test.TestConstants;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.domain.UploadRejectionReason;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadRejectedException;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import com.wilton.playground.resource.service.exception.UploadNotPermittedException;
import com.wilton.playground.resource.service.exception.UploadTargetNotFoundException;
import com.wilton.playground.resource.service.exception.UploadTargetUnavailableException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ResourceServiceImplConfirmTest {

    private static final Long RESOURCE_ID = 10L;
    private static final String KEY = "uploads/f.bin";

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
        allowConfirm(true);
        when(resourceMetadataRepository.save(any(ResourceMetadata.class))).thenAnswer(inv -> inv.getArgument(0));
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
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
        row.setMimeType("image/jpeg");
        row.setFilename("photo.jpg");
        row.setSize(1024L);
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
        void notUploader_throwsNotFound_identicalToUnknownId() {
            requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            allowConfirm(false);

            Throwable thrown = catchThrowable(() -> service.lockPendingUpload(
                    RESOURCE_ID, UploadPurpose.USER_PROFILE_PICTURE, principal.id(), principal));

            assertNotFound(thrown, RESOURCE_ID);
        }
    }

    @Nested
    class VerifyAndPromote {

        @Test
        void rejected_propagates_rowStaysRequested_nothingSaved() {
            ResourceMetadata row = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            when(uploadVerifier.verify(row))
                    .thenThrow(new UploadRejectedException(UploadRejectionReason.CONTENT_MISMATCH));

            Throwable thrown = catchThrowable(() -> service.verifyAndPromote(row, null));

            assertThat(thrown).isInstanceOf(UploadRejectedException.class);
            assertThat(((UploadRejectedException) thrown).getReason())
                    .isEqualTo(UploadRejectionReason.CONTENT_MISMATCH);
            assertThat(row.getResourceStatus()).isEqualTo(ResourceStatus.REQUESTED);
            assertThat(row.getMimeType()).isEqualTo("image/jpeg");
            assertThat(row.getFilename()).isEqualTo("photo.jpg");
            verify(resourceMetadataRepository, never()).save(any());
        }

        @Test
        void verified_storesDetectedTypeAndMeasuredSize_promotes() {
            ResourceMetadata row = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            when(uploadVerifier.verify(row)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.PNG, 900L));

            ResourceMetadata result = service.verifyAndPromote(row, null);

            assertThat(result.getMimeType()).isEqualTo("image/png");
            assertThat(result.getSize()).isEqualTo(900L);
            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
        }

        @Test
        void detectedDiffersFromDeclared_renamesStoredExtension() {
            ResourceMetadata row = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            when(uploadVerifier.verify(row)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.PNG, 1024L));

            ResourceMetadata result = service.verifyAndPromote(row, null);

            assertThat(result.getFilename()).isEqualTo("photo.png");
        }

        @Test
        void detectedEqualsDeclared_keepsFilename() {
            ResourceMetadata row = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            row.setFilename("photo.jpeg");
            when(uploadVerifier.verify(row)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            ResourceMetadata result = service.verifyAndPromote(row, null);

            assertThat(result.getFilename()).isEqualTo("photo.jpeg");
        }

        @Test
        void verified_setsPermanent_keepsOwnerWhenLinkNull() {
            ResourceMetadata row = requestedRow(UploadPurpose.GAME_MEDIA, 5L);
            when(uploadVerifier.verify(row)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            ResourceMetadata result = service.verifyAndPromote(row, null);

            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            assertThat(result.getOwnerEntityId()).isEqualTo(5L);
            verify(resourceMetadataRepository).save(row);
        }

        @Test
        void linkOwnerEntityId_overwritesOwnerEntity() {
            ResourceMetadata row = requestedRow(UploadPurpose.CHAT_MEDIA, 7L);
            when(uploadVerifier.verify(row)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            ResourceMetadata result = service.verifyAndPromote(row, 99L);

            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            assertThat(result.getOwnerEntityId()).isEqualTo(99L);
        }
    }

    @Nested
    class SingleReplace {

        private ResourceMetadata permanentRow(Long id, Long ownerEntityId, String key) {
            ResourceMetadata row = new ResourceMetadata();
            row.setId(id);
            row.setPurpose(UploadPurpose.USER_PROFILE_PICTURE);
            row.setOwnerEntityId(ownerEntityId);
            row.setKey(key);
            row.setResourceStatus(ResourceStatus.PERMANENT);
            return row;
        }

        @Test
        void singlePurpose_locksSlot_deletesPreviousWhileStillRequested_thenPromotes() {
            ResourceMetadata pending = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, 7L);
            ResourceMetadata previous = permanentRow(20L, 7L, "user/7/old.png");
            when(uploadVerifier.verify(pending)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.PNG, 900L));
            when(resourceMetadataRepository.findByPurposeAndOwnerEntityIdAndResourceStatus(
                            UploadPurpose.USER_PROFILE_PICTURE, 7L, ResourceStatus.PERMANENT))
                    .thenReturn(List.of(previous));
            List<ResourceStatus> statusAtDelete = new ArrayList<>();
            List<String> mimeTypeAtDelete = new ArrayList<>();
            doAnswer(invocation -> {
                        statusAtDelete.add(pending.getResourceStatus());
                        mimeTypeAtDelete.add(pending.getMimeType());
                        return null;
                    })
                    .when(resourceMetadataRepository)
                    .deleteAllInBatch(List.of(previous));

            ResourceMetadata result = service.verifyAndPromote(pending, null);

            InOrder inOrder = inOrder(uploadVerifier, advisoryLock, resourceMetadataRepository);
            inOrder.verify(uploadVerifier).verify(pending);
            inOrder.verify(advisoryLock).lock(List.of("USER_PROFILE_PICTURE:7"));
            inOrder.verify(resourceMetadataRepository)
                    .findByPurposeAndOwnerEntityIdAndResourceStatus(
                            UploadPurpose.USER_PROFILE_PICTURE, 7L, ResourceStatus.PERMANENT);
            inOrder.verify(resourceMetadataRepository).deleteAllInBatch(List.of(previous));
            inOrder.verify(resourceMetadataRepository).save(pending);
            assertThat(statusAtDelete).containsExactly(ResourceStatus.REQUESTED);
            assertThat(mimeTypeAtDelete).containsExactly("image/jpeg");
            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            verify(resourceMetadataRepository, never()).delete(any(ResourceMetadata.class));
            verify(resourceMetadataRepository, never()).deleteAll(anyIterable());

            verify(s3StorageClient, never()).deleteObject(any());
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(s3StorageClient).deleteObject("user/7/old.png");
        }

        @Test
        void singlePurpose_withLinkOwner_locksAndReadsTheFinalOwner() {
            ResourceMetadata pending = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, 7L);
            when(uploadVerifier.verify(pending)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            service.verifyAndPromote(pending, 9L);

            verify(advisoryLock).lock(List.of("USER_PROFILE_PICTURE:9"));
            verify(resourceMetadataRepository)
                    .findByPurposeAndOwnerEntityIdAndResourceStatus(
                            UploadPurpose.USER_PROFILE_PICTURE, 9L, ResourceStatus.PERMANENT);
            verify(advisoryLock, never()).lock(List.of("USER_PROFILE_PICTURE:7"));
        }

        @Test
        void noPrevious_deletesNothing() {
            ResourceMetadata pending = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, 7L);
            when(uploadVerifier.verify(pending)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            ResourceMetadata result = service.verifyAndPromote(pending, null);

            verify(advisoryLock).lock(List.of("USER_PROFILE_PICTURE:7"));
            verify(resourceMetadataRepository, never()).deleteAllInBatch(anyIterable());
            assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
        }

        @Test
        void gameMedia_takesNoSlotLock() {
            ResourceMetadata pending = requestedRow(UploadPurpose.GAME_MEDIA, 5L);
            when(uploadVerifier.verify(pending)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            ResourceMetadata result = service.verifyAndPromote(pending, null);

            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            verifyNoInteractions(advisoryLock);
            verify(resourceMetadataRepository, never())
                    .findByPurposeAndOwnerEntityIdAndResourceStatus(any(), any(), any());
            verify(resourceMetadataRepository, never()).deleteAllInBatch(anyIterable());
        }

        @Test
        void rejected_takesNoSlotLock_deletesNothing() {
            ResourceMetadata pending = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, 7L);
            when(uploadVerifier.verify(pending))
                    .thenThrow(new UploadRejectedException(UploadRejectionReason.CONTENT_MISMATCH));

            Throwable thrown = catchThrowable(() -> service.verifyAndPromote(pending, null));

            assertThat(thrown).isInstanceOf(UploadRejectedException.class);
            verifyNoInteractions(advisoryLock);
            verify(resourceMetadataRepository, never()).deleteAllInBatch(anyIterable());
            assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
        }
    }

    @Nested
    class GetCurrentByOwners {

        @Test
        void getCurrentByOwners_nonSinglePurpose_throws() {
            Throwable thrown = catchThrowable(() -> service.getCurrentByOwners(UploadPurpose.GAME_MEDIA, List.of(5L)));

            assertThat(thrown).isInstanceOf(IllegalArgumentException.class);
            verifyNoInteractions(resourceMetadataRepository);
        }

        @Test
        void getCurrentByOwners_noIds_queriesNothing() {
            assertThat(service.getCurrentByOwners(UploadPurpose.USER_PROFILE_PICTURE, List.of()))
                    .isEmpty();
            verifyNoInteractions(resourceMetadataRepository);
        }

        @Test
        void getCurrentByOwners_keysTheCurrentRowByOwner() {
            ResourceMetadata first = new ResourceMetadata();
            first.setOwnerEntityId(1L);
            ResourceMetadata second = new ResourceMetadata();
            second.setOwnerEntityId(2L);
            List<Long> owners = List.of(1L, 2L, 3L);
            when(resourceMetadataRepository.findByPurposeAndOwnerEntityIdInAndResourceStatus(
                            UploadPurpose.USER_PROFILE_PICTURE, owners, ResourceStatus.PERMANENT))
                    .thenReturn(List.of(first, second));

            assertThat(service.getCurrentByOwners(UploadPurpose.USER_PROFILE_PICTURE, owners))
                    .containsOnly(Map.entry(1L, first), Map.entry(2L, second));
        }
    }

    @Nested
    class ConfirmUpload {

        @BeforeEach
        void stubGuard() {
            when(uploadTargetGuards.forPurpose(any())).thenReturn(guard);
            when(guard.check(any(), any(), any())).thenReturn(new UploadTargetDecision.Allowed());
        }

        private void guardDecides(UploadTargetDecision decision) {
            when(guard.check(any(), any(), any())).thenReturn(decision);
        }

        private void assertNothingVerifiedOrSaved() {
            verify(uploadVerifier, never()).verify(any());
            verify(resourceMetadataRepository, never()).save(any());
        }

        @ParameterizedTest
        @EnumSource(
                value = UploadPurpose.class,
                names = {"GAME_MEDIA", "CHAT_MEDIA"})
        void nonGenericRow_throwsNotFound_beforeGuard(UploadPurpose purpose) {
            requestedRow(purpose, 5L);

            Throwable thrown = catchThrowable(() -> service.confirmUpload(RESOURCE_ID, principal));

            assertNotFound(thrown, RESOURCE_ID);
            verifyNoInteractions(guard);
            assertNothingVerifiedOrSaved();
        }

        @Test
        void ownProfilePicture_promotes() {
            ResourceMetadata row = requestedRow(UploadPurpose.USER_PROFILE_PICTURE, principal.id());
            when(uploadVerifier.verify(row)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            ResourceMetadata result = service.confirmUpload(RESOURCE_ID, principal);

            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            assertThat(result.getOwnerEntityId()).isEqualTo(principal.id());
        }

        @Test
        void logoRow_isConfirmedGenerically_guardRunsOnTheRowOwner_thenPromotes() {
            ResourceMetadata row = requestedRow(UploadPurpose.LEAGUE_LOGO, 9L);
            when(uploadVerifier.verify(row)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            ResourceMetadata result = service.confirmUpload(RESOURCE_ID, principal);

            assertThat(result.getResourceStatus()).isEqualTo(ResourceStatus.PERMANENT);
            assertThat(result.getOwnerEntityId()).isEqualTo(9L);
            verify(guard).check(UploadPurpose.LEAGUE_LOGO, 9L, principal);
        }

        @Test
        void notUploader_throwsNotFound_beforeGuard() {
            requestedRow(UploadPurpose.LEAGUE_LOGO, 9L);
            allowConfirm(false);

            Throwable thrown = catchThrowable(() -> service.confirmUpload(RESOURCE_ID, principal));

            assertNotFound(thrown, RESOURCE_ID);
            verifyNoInteractions(guard);
            assertNothingVerifiedOrSaved();
        }

        @Test
        void guardNotFound_throwsUploadTargetNotFound_withRowOwner_nothingVerified() {
            ResourceMetadata row = requestedRow(UploadPurpose.LEAGUE_LOGO, 9L);
            guardDecides(new UploadTargetDecision.NotFound());

            Throwable thrown = catchThrowable(() -> service.confirmUpload(RESOURCE_ID, principal));

            assertThat(thrown).isInstanceOf(UploadTargetNotFoundException.class);
            assertThat(((UploadTargetNotFoundException) thrown).getTargetId()).isEqualTo(9L);
            assertThat(row.getResourceStatus()).isEqualTo(ResourceStatus.REQUESTED);
            assertNothingVerifiedOrSaved();
        }

        @Test
        void guardDenied_throwsUploadNotPermitted_nothingVerified() {
            ResourceMetadata row = requestedRow(UploadPurpose.LEAGUE_LOGO, 9L);
            guardDecides(new UploadTargetDecision.Denied());

            Throwable thrown = catchThrowable(() -> service.confirmUpload(RESOURCE_ID, principal));

            assertThat(thrown).isInstanceOf(UploadNotPermittedException.class);
            assertThat(row.getResourceStatus()).isEqualTo(ResourceStatus.REQUESTED);
            assertNothingVerifiedOrSaved();
        }

        @Test
        void guardUnavailable_throwsUploadTargetUnavailable_withCode_nothingVerified() {
            ResourceMetadata row = requestedRow(UploadPurpose.LEAGUE_LOGO, 9L);
            guardDecides(new UploadTargetDecision.Unavailable("TARGET_ARCHIVED"));

            Throwable thrown = catchThrowable(() -> service.confirmUpload(RESOURCE_ID, principal));

            assertThat(thrown).isInstanceOf(UploadTargetUnavailableException.class);
            assertThat(((UploadTargetUnavailableException) thrown).getCode()).isEqualTo("TARGET_ARCHIVED");
            assertThat(row.getResourceStatus()).isEqualTo(ResourceStatus.REQUESTED);
            assertNothingVerifiedOrSaved();
        }

        @Test
        void inOrder_lock_uploaderCheck_guard_verify() {
            ResourceMetadata row = requestedRow(UploadPurpose.LEAGUE_LOGO, 9L);
            when(uploadVerifier.verify(row)).thenReturn(new UploadVerifier.VerifiedUpload(FileFormat.JPEG, 1024L));

            service.confirmUpload(RESOURCE_ID, principal);

            InOrder inOrder = inOrder(resourceMetadataRepository, permissionService, guard, uploadVerifier);
            inOrder.verify(resourceMetadataRepository)
                    .findWithLockByIdAndResourceStatus(RESOURCE_ID, ResourceStatus.REQUESTED);
            inOrder.verify(permissionService)
                    .hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class));
            inOrder.verify(guard).check(UploadPurpose.LEAGUE_LOGO, 9L, principal);
            inOrder.verify(uploadVerifier).verify(row);
        }
    }
}
