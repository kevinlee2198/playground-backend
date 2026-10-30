package com.wilton.playground.resource.service.impl;

import com.wilton.playground.common.domain.Scrollable;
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
import com.wilton.playground.configuration.ResourceStorageProperties;
import com.wilton.playground.configuration.properties.PlaygroundConfigurationProperties;
import com.wilton.playground.resource.domain.ResourceKeyGenerator;
import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceOwnerType;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.ResourceStorageType;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.ResourceService;
import com.wilton.playground.resource.service.S3StorageClient;
import com.wilton.playground.resource.service.dto.PresignedUrlResponse;
import com.wilton.playground.resource.service.dto.RequestUploadRequest;
import com.wilton.playground.user.repository.PlaygroundUserRepository;
import dev.cerbos.sdk.PlanResourcesResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
    private final ResourceStorageProperties storageProperties;
    private final PlaygroundUserRepository playgroundUserRepository;
    private final PermissionService permissionService;

    @Autowired
    public ResourceServiceImpl(
            ResourceMetadataRepository resourceMetadataRepository,
            S3StorageClient s3StorageClient,
            PlaygroundConfigurationProperties configProperties,
            PlaygroundUserRepository playgroundUserRepository,
            PermissionService permissionService) {
        this.resourceMetadataRepository = resourceMetadataRepository;
        this.s3StorageClient = s3StorageClient;
        this.storageProperties = configProperties.getStorage();
        this.playgroundUserRepository = playgroundUserRepository;
        this.permissionService = permissionService;
    }

    @Override
    @Transactional
    public PresignedUrlResponse requestUpload(RequestUploadRequest request, PlaygroundPrincipal principal) {
        String key = ResourceKeyGenerator.generateKey(request.ownerType(), request.ownerEntityId(), request.filename());

        ResourceMetadata resourceMetadata = new ResourceMetadata();
        resourceMetadata.setOwnerType(request.ownerType());
        resourceMetadata.setOwnerEntityId(request.ownerEntityId());
        resourceMetadata.setFilename(request.filename());
        resourceMetadata.setKey(key);
        resourceMetadata.setSize(request.size());
        resourceMetadata.setMimeType(request.mimeType());
        resourceMetadata.setStorageType(request.storageType());
        resourceMetadata.setUser(playgroundUserRepository.getReferenceById(principal.id()));
        resourceMetadata.setResourceStatus(ResourceStatus.REQUESTED);
        resourceMetadata = resourceMetadataRepository.save(resourceMetadata);

        String url = null;
        if (request.storageType() == ResourceStorageType.REMOTE) {
            url = s3StorageClient.generatePresignedUploadUrl(key, request.mimeType());
        }

        log.debug("Upload requested for resource {}", resourceMetadata.getId());
        return new PresignedUrlResponse(url, key, resourceMetadata.getId());
    }

    @Override
    @Transactional
    public ResourceMetadata confirmUpload(Long resourceId, PlaygroundPrincipal principal) {
        ResourceMetadata saved = verifyAndPromote(
                lockPendingUpload(resourceId, ResourceOwnerType.USER, principal.id(), principal), null);
        log.debug("Upload confirmed for resource {}", resourceId);
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ResourceMetadata lockPendingUpload(
            Long resourceId,
            ResourceOwnerType expectedOwnerType,
            Long expectedOwnerEntityId,
            PlaygroundPrincipal principal) {
        ResourceMetadata pending = resourceMetadataRepository
                .findWithLockByIdAndResourceStatus(resourceId, ResourceStatus.REQUESTED)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));

        // Wrong context is indistinguishable from an unknown id, and is decided before the uploader check.
        if (pending.getOwnerType() != expectedOwnerType
                || (expectedOwnerEntityId != null && !expectedOwnerEntityId.equals(pending.getOwnerEntityId()))) {
            throw new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId);
        }

        SecurityUtil.canUserPerformActionStrict(
                permissionService,
                principal,
                RESOURCE_NAME,
                pending,
                PlaygroundResourceAction.CONFIRM,
                resourceOwnerEnricher(pending));
        return pending;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ResourceMetadata verifyAndPromote(ResourceMetadata pending, Long linkOwnerEntityId) {
        if (pending.getStorageType() == ResourceStorageType.REMOTE) {
            if (!s3StorageClient.objectExists(pending.getKey())) {
                throw new ResourceNotFoundException(RESOURCE_NAME, "id", pending.getId());
            }
        } else {
            Path filePath = Path.of(storageProperties.getLocal().getPath(), pending.getKey());
            if (!Files.exists(filePath)) {
                throw new ResourceNotFoundException(RESOURCE_NAME, "key", pending.getKey());
            }
        }

        pending.setResourceStatus(ResourceStatus.PERMANENT);
        if (linkOwnerEntityId != null) {
            pending.setOwnerEntityId(linkOwnerEntityId);
        }
        return resourceMetadataRepository.save(pending);
    }

    @Override
    @Transactional(readOnly = true)
    public String generateDownloadUrl(Long resourceId) {
        ResourceMetadata resourceMetadata = resourceMetadataRepository
                .findByIdAndResourceStatus(resourceId, ResourceStatus.PERMANENT)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));

        if (resourceMetadata.getStorageType() == ResourceStorageType.LOCAL) {
            return storageProperties.getLocal().getPath() + "/" + resourceMetadata.getKey();
        }

        return s3StorageClient.generatePresignedDownloadUrl(resourceMetadata.getKey());
    }

    @Override
    @Transactional
    public void deleteResource(Long resourceId, PlaygroundPrincipal principal) {
        ResourceMetadata resourceMetadata = resourceMetadataRepository
                .findById(resourceId)
                .orElseThrow(() -> new ResourceNotFoundException(RESOURCE_NAME, "id", resourceId));

        SecurityUtil.canUserPerformActionStrict(
                permissionService,
                principal,
                RESOURCE_NAME,
                resourceMetadata,
                PlaygroundResourceAction.DELETE,
                resourceOwnerEnricher(resourceMetadata));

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
        ResourceStorageType storageType = resource.getStorageType();
        String key = resource.getKey();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    deleteBackingFile(storageType, key);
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
            ResourceOwnerType ownerType, Long ownerEntityId, Scrollable scrollable) {
        return resourceMetadataRepository.findByOwnerTypeAndOwnerEntityIdAndResourceStatus(
                ownerType,
                ownerEntityId,
                ResourceStatus.PERMANENT,
                scrollable.position(),
                scrollable.limit(),
                scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<ResourceMetadata> getResourcesByOwners(
            ResourceOwnerType ownerType, Collection<Long> ownerEntityIds, Scrollable scrollable) {
        return resourceMetadataRepository.findByOwnerTypeAndOwnerEntityIdInAndResourceStatus(
                ownerType,
                ownerEntityIds,
                ResourceStatus.PERMANENT,
                scrollable.position(),
                scrollable.limit(),
                scrollable.sort());
    }

    @Override
    @Transactional
    public int cleanupStaleResources(Instant threshold) {
        ScrollPosition scrollPosition = ScrollPosition.keyset();
        Limit limit = Limit.of(1_000);
        Sort sort = Sort.by("id");
        int numDeleted = 0;

        Window<ResourceMetadata> batch = resourceMetadataRepository.findByResourceStatusAndCreatedDateBefore(
                ResourceStatus.REQUESTED, threshold, scrollPosition, limit, sort);

        while (!batch.isEmpty()) {
            deleteBackingFiles(batch);
            resourceMetadataRepository.deleteAll(batch);
            numDeleted += batch.size();

            if (!batch.hasNext()) {
                break;
            }
            scrollPosition = batch.positionAt(batch.size() - 1);
            batch = resourceMetadataRepository.findByResourceStatusAndCreatedDateBefore(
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
                cb.equal(root.get("ownerType"), ResourceOwnerType.GAME),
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

    private void deleteBackingFiles(Iterable<ResourceMetadata> resources) {
        List<String> s3Keys = new ArrayList<>();

        for (ResourceMetadata resource : resources) {
            switch (resource.getStorageType()) {
                case REMOTE -> s3Keys.add(resource.getKey());
                case LOCAL -> deleteLocalFile(resource.getKey());
            }
        }

        if (!s3Keys.isEmpty()) {
            s3StorageClient.deleteObjects(s3Keys);
        }
    }

    private void deleteBackingFile(ResourceStorageType storageType, String key) {
        switch (storageType) {
            case REMOTE -> s3StorageClient.deleteObject(key);
            case LOCAL -> deleteLocalFile(key);
        }
    }

    private void deleteLocalFile(String key) {
        try {
            Files.deleteIfExists(Path.of(storageProperties.getLocal().getPath(), key));
        } catch (IOException e) {
            log.warn("Failed to delete local file: {}", key, e);
        }
    }
}
