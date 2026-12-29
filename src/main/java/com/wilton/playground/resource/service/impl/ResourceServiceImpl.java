package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.SizeException;
import com.wilton.playground.common.repository.AdvisoryLock;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceKeyGenerator;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.CleanUpload;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.dto.DeleteOutcome;
import com.wilton.playground.resource.service.dto.PresignedUpload;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class ResourceServiceImpl implements ResourceService {
    private static final Logger log = LoggerFactory.getLogger(ResourceServiceImpl.class);
    private static final String RESOURCE_NAME = "resource_metadata";

    private final ResourceMetadataRepository resourceMetadataRepository;
    private final AdvisoryLock advisoryLock;
    private final S3StorageClient s3StorageClient;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final UploadTargetGuards uploadTargetGuards;
    private final UploadRateLimiter uploadRateLimiter;
    private final UploadVerifier uploadVerifier;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final TransactionTemplate transaction;

    @Autowired
    ResourceServiceImpl(
            ResourceMetadataRepository resourceMetadataRepository,
            AdvisoryLock advisoryLock,
            S3StorageClient s3StorageClient,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            UploadTargetGuards uploadTargetGuards,
            UploadRateLimiter uploadRateLimiter,
            UploadVerifier uploadVerifier,
            ApplicationEventPublisher applicationEventPublisher,
            PlatformTransactionManager transactionManager) {
        this.resourceMetadataRepository = resourceMetadataRepository;
        this.advisoryLock = advisoryLock;
        this.s3StorageClient = s3StorageClient;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.uploadTargetGuards = uploadTargetGuards;
        this.uploadRateLimiter = uploadRateLimiter;
        this.uploadVerifier = uploadVerifier;
        this.applicationEventPublisher = applicationEventPublisher;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    @Transactional
    public PresignedUrlResponse requestUpload(RequestUploadRequest request, PlaygroundPrincipal principal) {
        authorizeTarget(request.purpose(), request.targetId(), principal);
        FileFormat format = acceptedFormat(request);
        uploadRateLimiter.consume(principal.id());

        String key = ResourceKeyGenerator.generateKey(request.purpose(), request.targetId(), format);

        ResourceMetadata resourceMetadata = new ResourceMetadata();
        resourceMetadata.setPurpose(request.purpose());
        resourceMetadata.setOwnerEntityId(request.targetId());
        resourceMetadata.setKey(key);
        resourceMetadata.setSize(request.size());
        resourceMetadata.setFormat(format);
        resourceMetadata.setUser(playgroundUserRepository.getReferenceById(principal.id()));
        resourceMetadata.setResourceStatus(ResourceStatus.REQUESTED);
        resourceMetadata = resourceMetadataRepository.save(resourceMetadata);

        PresignedUpload upload =
                s3StorageClient.presignUpload(resourceMetadata.incomingKey(), format.mimeType(), request.size());
        return new PresignedUrlResponse(upload.url(), upload.headers(), key, resourceMetadata.getId());
    }

    private static FileFormat acceptedFormat(RequestUploadRequest request) {
        UploadPurpose purpose = request.purpose();
        FileFormat format = FileFormat.fromMime(request.mimeType())
                .filter(purpose::allows)
                .orElseThrow(InputNotAcceptedException::new);
        if (request.size() < 1) {
            throw new InputNotAcceptedException();
        }
        if (request.size() > purpose.maxBytes(format)) {
            throw new SizeException();
        }
        return format;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public CleanUpload cleanUpload(Long resourceId, PlaygroundPrincipal principal) {
        ResourceMetadata pending = transaction.execute(_ -> {
            ResourceMetadata row = resourceMetadataRepository
                    .findByIdAndResourceStatus(resourceId, ResourceStatus.REQUESTED)
                    .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));
            requireUploader(row, principal);
            authorizeTarget(row.getPurpose(), row.getOwnerEntityId(), principal);
            return row;
        });
        return uploadVerifier.clean(pending);
    }

    @Override
    @Transactional
    public ResourceMetadata confirmUpload(CleanUpload upload, PlaygroundPrincipal principal) {
        ResourceMetadata pending =
                lockPending(upload.resourceId(), row -> row.getPurpose().confirmedGenerically(), principal);
        authorizeTarget(pending.getPurpose(), pending.getOwnerEntityId(), principal);
        return promote(pending, upload, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ResourceMetadata> findConfirmedUpload(Long resourceId, PlaygroundPrincipal principal) {
        return resourceMetadataRepository
                .findByIdAndUser_IdAndResourceStatus(resourceId, principal.id(), ResourceStatus.PERMANENT)
                .filter(row -> row.getPurpose().confirmedGenerically())
                .filter(row -> isTargetVisible(row, principal));
    }

    private boolean isTargetVisible(ResourceMetadata row, PlaygroundPrincipal principal) {
        UploadPurpose purpose = row.getPurpose();
        return switch (uploadTargetGuards.forPurpose(purpose).check(purpose, row.getOwnerEntityId(), principal)) {
            case UploadTargetDecision.Allowed _, UploadTargetDecision.Denied _, UploadTargetDecision.Unavailable _ ->
                true;
            case UploadTargetDecision.NotFound _ -> false;
        };
    }

    private void authorizeTarget(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal) {
        switch (uploadTargetGuards.forPurpose(purpose).check(purpose, targetId, principal)) {
            case UploadTargetDecision.Allowed _ -> {}
            case UploadTargetDecision.NotFound _, UploadTargetDecision.Denied _, UploadTargetDecision.Unavailable _ ->
                throw new ResourceNotFoundException("upload target", "id", targetId);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ResourceMetadata lockPendingUpload(
            Long resourceId, UploadPurpose expectedPurpose, Long expectedOwnerEntityId, PlaygroundPrincipal principal) {
        return lockPending(
                resourceId,
                row -> row.getPurpose() == expectedPurpose
                        && (expectedOwnerEntityId == null || expectedOwnerEntityId.equals(row.getOwnerEntityId())),
                principal);
    }

    private ResourceMetadata lockPending(
            Long resourceId, Predicate<ResourceMetadata> inContext, PlaygroundPrincipal principal) {
        ResourceMetadata pending = resourceMetadataRepository
                .findWithLockByIdAndResourceStatus(resourceId, ResourceStatus.REQUESTED)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));

        if (!inContext.test(pending)) {
            throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
        }
        requireUploader(pending, principal);
        return pending;
    }

    private void requireUploader(ResourceMetadata pending, PlaygroundPrincipal principal) {
        if (!SecurityUtil.canUserPerformAction(
                permissionService,
                principal,
                RESOURCE_NAME,
                pending,
                PlaygroundResourceAction.CONFIRM,
                resourceOwnerEnricher(pending))) {
            SecurityUtil.logDenied(
                    log, principal, RESOURCE_NAME, pending.getId(), PlaygroundResourceAction.CONFIRM, "NOT_FOUND");
            throw new ResourceNotFoundException(RESOURCE_NAME, "id", pending.getId());
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ResourceMetadata promote(ResourceMetadata pending, CleanUpload upload, Long linkOwnerEntityId) {
        if (pending.getPurpose().single()) {
            replaceCurrent(pending, Objects.requireNonNullElse(linkOwnerEntityId, pending.getOwnerEntityId()));
        }

        pending.setFormat(upload.format());
        pending.setSize(upload.size());
        pending.setResourceStatus(ResourceStatus.PERMANENT);
        if (linkOwnerEntityId != null) {
            pending.setOwnerEntityId(linkOwnerEntityId);
        }
        deleteAfterCommit(pending.incomingKey());
        return resourceMetadataRepository.save(pending);
    }

    /**
     * Deletes the owner's current file of a single purpose, under the owner's slot lock, so that promoting
     * {@code pending} leaves exactly one. Runs before {@code pending} is mutated: the bulk delete auto-flushes, and
     * a flushed promote ahead of the delete would trip {@code resource_metadata_single_current_uidx}. Keep
     * {@code deleteAllInBatch}: {@code delete}, {@code deleteAll} and derived deletes queue per-entity DELETEs
     * that Hibernate flushes after the UPDATE.
     */
    private void replaceCurrent(ResourceMetadata pending, Long owner) {
        UploadPurpose purpose = pending.getPurpose();
        advisoryLock.lock(List.of(purpose.slotKey(owner)));
        List<ResourceMetadata> previous = resourceMetadataRepository.findByPurposeAndOwnerEntityIdAndResourceStatus(
                purpose, owner, ResourceStatus.PERMANENT);
        if (previous.isEmpty()) {
            return;
        }
        resourceMetadataRepository.deleteAllInBatch(previous);
        previous.forEach(resource -> deleteAfterCommit(resource.getKey()));
    }

    @Override
    @Transactional(readOnly = true)
    public String generateDownloadUrl(Long resourceId) {
        ResourceMetadata resourceMetadata = resourceMetadataRepository
                .findByIdAndResourceStatus(resourceId, ResourceStatus.PERMANENT)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));

        FileFormat format = resourceMetadata.getFormat();
        return s3StorageClient.generatePresignedDownloadUrl(
                resourceMetadata.getKey(), format.mimeType(), "inline; filename=\"" + format.filename() + "\"");
    }

    @Override
    @Transactional
    public void deleteResource(Long resourceId, PlaygroundPrincipal principal) {
        ResourceMetadata resourceMetadata = resourceMetadataRepository
                .findByIdAndResourceStatus(resourceId, ResourceStatus.PERMANENT)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));
        UploadPurpose purpose = resourceMetadata.getPurpose();
        if (!purpose.confirmedGenerically()) {
            throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
        }

        Long owner = resourceMetadata.getOwnerEntityId();
        switch (uploadTargetGuards.forPurpose(purpose).check(purpose, owner, principal)) {
            case UploadTargetDecision.Allowed _, UploadTargetDecision.Unavailable _ -> {}
            case UploadTargetDecision.NotFound _, UploadTargetDecision.Denied _ ->
                throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
        }

        if (purpose.single()) {
            advisoryLock.lock(List.of(purpose.slotKey(owner)));
            // Must query: findById/getReferenceById return the entity cached at step 1 and miss a replace that
            // committed while we waited on the slot.
            if (!resourceMetadataRepository.existsById(resourceId)) {
                throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
            }
        }

        resourceMetadataRepository.delete(resourceMetadata);
        deleteAfterCommit(resourceMetadata.getKey());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteForOwningModule(Long resourceId) {
        ResourceMetadata resourceMetadata = resourceMetadataRepository
                .findById(resourceId)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));

        resourceMetadataRepository.delete(resourceMetadata);
        deleteAfterCommit(resourceMetadata.getKey());
    }

    private void deleteAfterCommit(String key) {
        applicationEventPublisher.publishEvent(new StoredFileRemovedEvent(key));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ResourceMetadata> getResourcesByOwner(
            UploadPurpose purpose, Long ownerEntityId, Scrollable scrollable) {
        return resourceMetadataRepository.findByPurposeAndOwnerEntityIdAndResourceStatus(
                purpose,
                ownerEntityId,
                ResourceStatus.PERMANENT,
                scrollable.position(),
                scrollable.limit(),
                scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ResourceMetadata> getResourcesByOwners(
            UploadPurpose purpose, Collection<Long> ownerEntityIds, Scrollable scrollable) {
        return resourceMetadataRepository.findByPurposeAndOwnerEntityIdInAndResourceStatus(
                purpose,
                ownerEntityIds,
                ResourceStatus.PERMANENT,
                scrollable.position(),
                scrollable.limit(),
                scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ResourceMetadata> getCurrentByOwners(UploadPurpose purpose, Collection<Long> ownerEntityIds) {
        if (!purpose.single()) {
            throw new IllegalArgumentException("Not a single-file purpose: " + purpose);
        }
        if (ownerEntityIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, ResourceMetadata> current = new HashMap<>();
        for (ResourceMetadata resource : resourceMetadataRepository.findByPurposeAndOwnerEntityIdInAndResourceStatus(
                purpose, ownerEntityIds, ResourceStatus.PERMANENT)) {
            current.put(resource.getOwnerEntityId(), resource);
        }
        return current;
    }

    @Override
    @Transactional
    public int cleanupStaleResources(Instant threshold) {
        ScrollPosition scrollPosition = ScrollPosition.keyset();
        Limit limit = Limit.of(S3StorageClient.MAX_KEYS_PER_DELETE / 2);
        Sort sort = Sort.by("id");
        int numDeleted = 0;

        Window<ResourceMetadata> batch = resourceMetadataRepository.findWithLockByResourceStatusAndCreatedDateBefore(
                ResourceStatus.REQUESTED, threshold, scrollPosition, limit, sort);

        while (!batch.isEmpty()) {
            DeleteOutcome outcome = deleteBackingFiles(batch);
            Set<String> failedKeys = outcome.failedKeys();
            List<ResourceMetadata> deletable = batch.stream()
                    .filter(resource -> keysOf(resource).noneMatch(failedKeys::contains))
                    .toList();
            resourceMetadataRepository.deleteAll(deletable);
            numDeleted += deletable.size();
            if (!failedKeys.isEmpty()) {
                log.warn("stale_object_delete_failed count={} codes={}", failedKeys.size(), outcome.errorCodes());
            }

            if (!batch.hasNext()) {
                break;
            }
            scrollPosition = batch.positionAt(batch.size() - 1);
            batch = resourceMetadataRepository.findWithLockByResourceStatusAndCreatedDateBefore(
                    ResourceStatus.REQUESTED, threshold, scrollPosition, limit, sort);
        }

        return numDeleted;
    }

    private static ResourceAttributeEnricher resourceOwnerEnricher(ResourceMetadata resourceMetadata) {
        return () -> Map.of(
                "owner",
                PermissionAttribute.stringValue(resourceMetadata.getCreatedBy().toString()));
    }

    private DeleteOutcome deleteBackingFiles(Window<ResourceMetadata> resources) {
        List<String> s3Keys =
                resources.stream().flatMap(ResourceServiceImpl::keysOf).toList();
        return s3StorageClient.deleteObjects(s3Keys);
    }

    private static Stream<String> keysOf(ResourceMetadata pending) {
        return Stream.of(pending.incomingKey(), pending.getKey());
    }
}
