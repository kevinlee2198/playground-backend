package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.InvalidInputException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.queryplan.AttributeMapping;
import com.wilton.playground.common.security.queryplan.JpaQueryPlanAdapter;
import com.wilton.playground.common.security.queryplan.QueryPlanResult;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.resource.domain.ContentDispositions;
import com.wilton.playground.resource.domain.FileFormat;
import com.wilton.playground.resource.domain.ResourceKeyGenerator;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadFilenameSanitizer;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.dto.DeleteOutcome;
import com.wilton.playground.resource.service.dto.PresignedUpload;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.resource.service.exception.UploadNotPermittedException;
import com.wilton.playground.resource.service.exception.UploadTargetNotFoundException;
import com.wilton.playground.resource.service.exception.UploadTargetUnavailableException;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ResourceServiceImpl implements ResourceService {
    private static final Logger log = LoggerFactory.getLogger(ResourceServiceImpl.class);

    private static final Map<String, AttributeMapping<ResourceMetadata>> RESOURCE_ATTR_MAP =
            Map.of("request.resource.attr.owner", new AttributeMapping.PathMapping<>(root -> root.get("createdBy")));

    private final ResourceMetadataRepository resourceMetadataRepository;
    private final S3StorageClient s3StorageClient;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;
    private final UploadTargetGuards uploadTargetGuards;
    private final UploadRateLimiter uploadRateLimiter;
    private final UploadVerifier uploadVerifier;

    @Autowired
    public ResourceServiceImpl(
            ResourceMetadataRepository resourceMetadataRepository,
            S3StorageClient s3StorageClient,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService,
            UploadTargetGuards uploadTargetGuards,
            UploadRateLimiter uploadRateLimiter,
            UploadVerifier uploadVerifier) {
        this.resourceMetadataRepository = resourceMetadataRepository;
        this.s3StorageClient = s3StorageClient;
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
        this.uploadTargetGuards = uploadTargetGuards;
        this.uploadRateLimiter = uploadRateLimiter;
        this.uploadVerifier = uploadVerifier;
    }

    @Override
    @Transactional
    public PresignedUrlResponse requestUpload(RequestUploadRequest request, PlaygroundPrincipal principal) {
        authorizeTarget(
                request.purpose(),
                request.targetId(),
                principal,
                () -> new UploadTargetNotFoundException(request.targetId()));
        FileFormat format = acceptedFormat(request);
        uploadRateLimiter.consume(principal.id());

        String key = ResourceKeyGenerator.generateKey(request.purpose(), request.targetId(), format);

        ResourceMetadata resourceMetadata = new ResourceMetadata();
        resourceMetadata.setPurpose(request.purpose());
        resourceMetadata.setOwnerEntityId(request.targetId());
        resourceMetadata.setFilename(UploadFilenameSanitizer.sanitize(request.filename(), format));
        resourceMetadata.setKey(key);
        resourceMetadata.setSize(request.size());
        resourceMetadata.setMimeType(format.mimeType());
        resourceMetadata.setUser(playgroundUserRepository.getReferenceById(principal.id()));
        resourceMetadata.setResourceStatus(ResourceStatus.REQUESTED);
        resourceMetadata = resourceMetadataRepository.save(resourceMetadata);

        PresignedUpload upload = s3StorageClient.presignUpload(key, format.mimeType(), request.size());

        log.debug("Upload requested for resource {}", resourceMetadata.getId());
        return new PresignedUrlResponse(upload.url(), upload.headers(), key, resourceMetadata.getId());
    }

    /** The declared type must be allowed for the purpose, checked before the size so a video is never "too large". */
    private static FileFormat acceptedFormat(RequestUploadRequest request) {
        UploadPurpose purpose = request.purpose();
        FileFormat format = FileFormat.fromMime(request.mimeType())
                .filter(purpose::allows)
                .orElseThrow(() -> new InvalidInputException("mimeType", "UNSUPPORTED_FILE_TYPE"));
        if (request.size() > purpose.maxBytes(format)) {
            throw new InvalidInputException("size", "FILE_TOO_LARGE");
        }
        return format;
    }

    @Override
    @Transactional
    public ResourceMetadata confirmUpload(Long resourceId, PlaygroundPrincipal principal) {
        ResourceMetadata pending =
                lockPending(resourceId, row -> row.getPurpose().confirmedGenerically(), principal);
        authorizeTarget(
                pending.getPurpose(),
                pending.getOwnerEntityId(),
                principal,
                () -> new UploadTargetNotFoundException(pending.getOwnerEntityId()));
        ResourceMetadata saved = verifyAndPromote(pending, null);
        log.debug("Upload confirmed for resource {}", resourceId);
        return saved;
    }

    /** Runs the purpose's guard on the target; anything but {@code Allowed} throws before any write or S3 call. */
    private void authorizeTarget(
            UploadPurpose purpose,
            Long targetId,
            PlaygroundPrincipal principal,
            Supplier<? extends RuntimeException> notFound) {
        switch (uploadTargetGuards.forPurpose(purpose).check(purpose, targetId, principal)) {
            case UploadTargetDecision.Allowed _ -> {}
            case UploadTargetDecision.NotFound _ -> throw notFound.get();
            case UploadTargetDecision.Denied _ -> throw new UploadNotPermittedException();
            case UploadTargetDecision.Unavailable unavailable ->
                throw new UploadTargetUnavailableException(unavailable.code());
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

        // Wrong context is indistinguishable from an unknown id, and is decided before the uploader check.
        if (!inContext.test(pending)) {
            throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
        }

        if (!SecurityUtil.canUserPerformAction(
                permissionService,
                principal,
                RESOURCE_NAME,
                pending,
                PlaygroundResourceAction.CONFIRM,
                resourceOwnerEnricher(pending))) {
            log.warn(
                    "authz_denied principalId={} kind={} id={} action={} outcome={}",
                    principal.id(),
                    RESOURCE_NAME,
                    resourceId,
                    PlaygroundResourceAction.CONFIRM,
                    "NOT_FOUND");
            throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
        }
        return pending;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ResourceMetadata verifyAndPromote(ResourceMetadata pending, Long linkOwnerEntityId) {
        FileFormat declared = FileFormat.fromMime(pending.getMimeType())
                .orElseThrow(() -> new IllegalStateException("Pending upload has a non-canonical MIME type"));
        UploadVerifier.VerifiedUpload verified = uploadVerifier.verify(pending);
        if (pending.getPurpose().single()) {
            replaceCurrent(pending, linkOwnerEntityId != null ? linkOwnerEntityId : pending.getOwnerEntityId());
        }

        if (verified.format() != declared) {
            pending.setFilename(UploadFilenameSanitizer.withExtension(pending.getFilename(), verified.format()));
        }
        pending.setMimeType(verified.format().mimeType());
        pending.setSize(verified.size());
        pending.setResourceStatus(ResourceStatus.PERMANENT);
        if (linkOwnerEntityId != null) {
            pending.setOwnerEntityId(linkOwnerEntityId);
        }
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
        resourceMetadataRepository.lockOwnerSlot(purpose.slotKey(owner));
        List<ResourceMetadata> previous = resourceMetadataRepository.findByPurposeAndOwnerEntityIdAndResourceStatus(
                purpose, owner, ResourceStatus.PERMANENT);
        if (previous.isEmpty()) {
            return;
        }
        resourceMetadataRepository.deleteAllInBatch(previous);
        previous.forEach(this::deleteBackingFileAfterCommit);
    }

    @Override
    @Transactional(readOnly = true)
    public String generateDownloadUrl(Long resourceId) {
        ResourceMetadata resourceMetadata = resourceMetadataRepository
                .findByIdAndResourceStatus(resourceId, ResourceStatus.PERMANENT)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));

        FileFormat format = FileFormat.fromMime(resourceMetadata.getMimeType())
                .orElseThrow(() ->
                        new IllegalStateException("Stored resource " + resourceId + " has a non-canonical MIME type"));
        return s3StorageClient.generatePresignedDownloadUrl(
                resourceMetadata.getKey(),
                format.mimeType(),
                ContentDispositions.inline(resourceMetadata.getFilename()));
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
            // PO-U4-1: an archived owner's logo may still be removed; only logo guards answer Unavailable for generic
            // purposes.
            case UploadTargetDecision.Allowed _, UploadTargetDecision.Unavailable _ -> {}
            case UploadTargetDecision.NotFound _ ->
                throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
            case UploadTargetDecision.Denied _ -> throw new UploadNotPermittedException();
        }

        if (purpose.single()) {
            resourceMetadataRepository.lockOwnerSlot(purpose.slotKey(owner));
            // Must query: findById/getReferenceById return the entity cached at step 1 and miss a replace that
            // committed while we waited on the slot.
            if (!resourceMetadataRepository.existsById(resourceId)) {
                throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
            }
        }

        resourceMetadataRepository.delete(resourceMetadata);
        deleteBackingFileAfterCommit(resourceMetadata);
        log.debug("Resource {} deleted", resourceId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteForOwningModule(Long resourceId) {
        ResourceMetadata resourceMetadata = resourceMetadataRepository
                .findById(resourceId)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));

        resourceMetadataRepository.delete(resourceMetadata);
        deleteBackingFileAfterCommit(resourceMetadata);
        log.debug("Resource {} deleted by owning module", resourceId);
    }

    /** Deletes the stored object once the row delete has committed; a failure leaves an orphan and is only logged. */
    private void deleteBackingFileAfterCommit(ResourceMetadata resource) {
        Long id = resource.getId();
        String key = resource.getKey();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    s3StorageClient.deleteObject(key);
                } catch (RuntimeException e) {
                    log.warn(
                            "orphaned_object resourceId={} reason={}",
                            id,
                            e.getClass().getSimpleName());
                }
            }
        });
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
        // The partial unique index guarantees at most one PERMANENT row per owner.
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
        Limit limit = Limit.of(1_000);
        Sort sort = Sort.by("id");
        int numDeleted = 0;

        Window<ResourceMetadata> batch = resourceMetadataRepository.findWithLockByResourceStatusAndCreatedDateBefore(
                ResourceStatus.REQUESTED, threshold, scrollPosition, limit, sort);

        while (!batch.isEmpty()) {
            DeleteOutcome outcome = deleteBackingFiles(batch);
            Set<String> failedKeys = outcome.failedKeys();
            List<ResourceMetadata> deletable = batch.stream()
                    .filter(resource -> !failedKeys.contains(resource.getKey()))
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

    @Override
    @Transactional(readOnly = true)
    public Window<ResourceMetadata> getGameMedia(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal, BlockedUserContext blockedUserContext) {
        if (principal == null) {
            principal = SecurityUtil.getAnonymousUser();
        }

        Specification<ResourceMetadata> baseSpec = (root, _, cb) -> cb.and(
                cb.equal(root.get("purpose"), UploadPurpose.GAME_MEDIA),
                cb.equal(root.get("ownerEntityId"), gameId),
                cb.equal(root.get("resourceStatus"), ResourceStatus.PERMANENT));

        PermissionPrincipal permPrincipal = SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContext);
        PlanResourcesResult plan = permissionService.planResources(permPrincipal, RESOURCE_NAME, "read");
        QueryPlanResult<ResourceMetadata> result = JpaQueryPlanAdapter.toSpecification(plan, RESOURCE_ATTR_MAP);

        Specification<ResourceMetadata> finalSpec =
                switch (result) {
                    case QueryPlanResult.AlwaysDenied<?> _ -> null;
                    case QueryPlanResult.AlwaysAllowed<?> _ -> baseSpec;
                    case QueryPlanResult.Conditional<ResourceMetadata> c -> baseSpec.and(c.specification());
                };

        if (finalSpec == null) {
            return Window.from(Collections.emptyList(), ignored -> ScrollPosition.keyset(), false);
        }

        return resourceMetadataRepository.findBy(
                finalSpec,
                q -> q.sortBy(scrollable.sort()).limit(scrollable.limit().max()).scroll(scrollable.position()));
    }

    private static ResourceAttributeEnricher resourceOwnerEnricher(ResourceMetadata resourceMetadata) {
        return () -> Map.of(
                "owner",
                PermissionAttribute.stringValue(resourceMetadata.getCreatedBy().toString()));
    }

    private DeleteOutcome deleteBackingFiles(Window<ResourceMetadata> resources) {
        List<String> s3Keys = resources.stream().map(ResourceMetadata::getKey).toList();
        return s3StorageClient.deleteObjects(s3Keys);
    }
}
