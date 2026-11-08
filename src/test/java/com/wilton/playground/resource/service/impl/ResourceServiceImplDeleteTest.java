package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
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
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.dto.DeleteOutcome;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import software.amazon.awssdk.core.exception.SdkClientException;

/**
 * Resource deletes remove the row inside the transaction and the backing object only after it
 * commits; a rolled-back delete must never touch storage.
 */
class ResourceServiceImplDeleteTest {

    private static final Long RESOURCE_ID = 10L;
    private static final String KEY = "uploads/secret-storage-key.png";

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

    @Mock
    private UploadVerifier uploadVerifier;

    private ResourceServiceImpl service;
    private PlaygroundPrincipal principal;
    private ResourceMetadata row;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        TransactionSynchronizationManager.initSynchronization();
        service = new ResourceServiceImpl(
                resourceMetadataRepository,
                s3StorageClient,
                playgroundUserRepository,
                permissionService,
                uploadTargetGuards,
                uploadRateLimiter,
                uploadVerifier);
        principal = TestConstants.principal(1L);

        row = new ResourceMetadata();
        row.setId(RESOURCE_ID);
        row.setKey(KEY);
        row.setPurpose(UploadPurpose.USER_PROFILE_PICTURE);
        row.setCreatedBy(principal.id());
        when(resourceMetadataRepository.findById(RESOURCE_ID)).thenReturn(Optional.of(row));
        when(permissionService.hasPermission(any(PermissionPrincipal.class), any(PermissionActionsOnResource.class)))
                .thenReturn(Map.of(PlaygroundResourceAction.DELETE, true));
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    /** A copy, so a callback can safely run while the manager's list is still registered. */
    private List<TransactionSynchronization> synchronizations() {
        return new ArrayList<>(TransactionSynchronizationManager.getSynchronizations());
    }

    @Test
    void deleteResource_deletesRowNow_objectOnlyAfterCommit() {
        service.deleteResource(RESOURCE_ID, principal);

        verify(resourceMetadataRepository).delete(row);
        verify(s3StorageClient, never()).deleteObject(any());

        synchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(s3StorageClient).deleteObject(KEY);
    }

    @ParameterizedTest
    @EnumSource(
            value = UploadPurpose.class,
            names = {"GAME_MEDIA", "CHAT_MEDIA"})
    void deleteResource_gameOrChatRow_throwsNotFound_beforeCerbos_keepsRow(UploadPurpose purpose) {
        row.setPurpose(purpose);

        assertThatThrownBy(() -> service.deleteResource(RESOURCE_ID, principal))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining(RESOURCE_ID.toString());

        verifyNoInteractions(permissionService);
        verify(resourceMetadataRepository, never()).delete(any(ResourceMetadata.class));
        verify(s3StorageClient, never()).deleteObject(any());
        assertThat(synchronizations()).isEmpty();
    }

    @Test
    void deleteForOwningModule_gameRow_stillDeletes() {
        row.setPurpose(UploadPurpose.GAME_MEDIA);

        service.deleteForOwningModule(RESOURCE_ID);

        verify(resourceMetadataRepository).delete(row);
        synchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(s3StorageClient).deleteObject(KEY);
    }

    @Test
    void rollback_neverDeletesObject() {
        service.deleteResource(RESOURCE_ID, principal);

        synchronizations().forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(s3StorageClient, never()).deleteObject(any());
    }

    @Test
    void afterCommitObjectDeleteFailure_isLoggedNotThrown() {
        doThrow(SdkClientException.create("down")).when(s3StorageClient).deleteObject(KEY);
        service.deleteResource(RESOURCE_ID, principal);

        Logger logger = (Logger) LoggerFactory.getLogger(ResourceServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatCode(() -> synchronizations().forEach(TransactionSynchronization::afterCommit))
                    .doesNotThrowAnyException();
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getFormattedMessage())
                .contains("orphaned_object")
                .contains("resourceId=" + RESOURCE_ID)
                .doesNotContain(KEY);
    }

    @Test
    void deleteForOwningModule_skipsCerbos_deletesAfterCommit() {
        service.deleteForOwningModule(RESOURCE_ID);

        verifyNoInteractions(permissionService);
        verify(resourceMetadataRepository).delete(row);
        verify(s3StorageClient, never()).deleteObject(any());

        synchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(s3StorageClient).deleteObject(KEY);
    }

    @Test
    void deleteForOwningModule_missingRow_throwsNotFound() {
        when(resourceMetadataRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.deleteForOwningModule(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
        verify(s3StorageClient, never()).deleteObject(any());
    }

    @Test
    void cleanupStaleResources_deletesObjectsThenRows() {
        Instant threshold = Instant.parse("2026-01-01T00:00:00Z");
        Window<ResourceMetadata> batch = Window.from(List.of(row), _ -> ScrollPosition.keyset(), false);
        when(resourceMetadataRepository.findWithLockByResourceStatusAndCreatedDateBefore(
                        ResourceStatus.REQUESTED, threshold, ScrollPosition.keyset(), Limit.of(1_000), Sort.by("id")))
                .thenReturn(batch);
        when(s3StorageClient.deleteObjects(List.of(KEY))).thenReturn(new DeleteOutcome(Set.of(), Set.of()));

        int deleted = service.cleanupStaleResources(threshold);

        assertThat(deleted).isEqualTo(1);
        InOrder inOrder = inOrder(s3StorageClient, resourceMetadataRepository);
        inOrder.verify(s3StorageClient).deleteObjects(List.of(KEY));
        inOrder.verify(resourceMetadataRepository).deleteAll(List.of(row));
    }

    @Test
    void cleanupStaleResources_allKeysFailed_deletesNoRows() {
        Instant threshold = Instant.parse("2026-01-01T00:00:00Z");
        Window<ResourceMetadata> batch = Window.from(List.of(row), _ -> ScrollPosition.keyset(), false);
        when(resourceMetadataRepository.findWithLockByResourceStatusAndCreatedDateBefore(
                        ResourceStatus.REQUESTED, threshold, ScrollPosition.keyset(), Limit.of(1_000), Sort.by("id")))
                .thenReturn(batch);
        when(s3StorageClient.deleteObjects(List.of(KEY)))
                .thenReturn(new DeleteOutcome(Set.of(KEY), Set.of("AccessDenied")));

        int deleted = service.cleanupStaleResources(threshold);

        assertThat(deleted).isZero();
        verify(resourceMetadataRepository).deleteAll(List.of());
    }

    @Test
    void cleanupStaleResources_failedKeys_areLoggedByCountAndCodeWithoutKeys() {
        Instant threshold = Instant.parse("2026-01-01T00:00:00Z");
        Window<ResourceMetadata> batch = Window.from(List.of(row), _ -> ScrollPosition.keyset(), false);
        when(resourceMetadataRepository.findWithLockByResourceStatusAndCreatedDateBefore(
                        ResourceStatus.REQUESTED, threshold, ScrollPosition.keyset(), Limit.of(1_000), Sort.by("id")))
                .thenReturn(batch);
        when(s3StorageClient.deleteObjects(List.of(KEY)))
                .thenReturn(new DeleteOutcome(Set.of(KEY), Set.of("AccessDenied")));

        Logger logger = (Logger) LoggerFactory.getLogger(ResourceServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            service.cleanupStaleResources(threshold);
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getFormattedMessage())
                .contains("stale_object_delete_failed")
                .contains("count=1")
                .contains("AccessDenied")
                .doesNotContain(KEY);
    }
}
