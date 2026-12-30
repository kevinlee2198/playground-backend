package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.FileRemoval;
import java.util.Collection;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class FileRemovalImpl implements FileRemoval {

    private final ResourceMetadataRepository resourceMetadataRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    FileRemovalImpl(
            ResourceMetadataRepository resourceMetadataRepository,
            ApplicationEventPublisher applicationEventPublisher) {
        this.resourceMetadataRepository = resourceMetadataRepository;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void removeAllOf(UploadPurpose purpose, Collection<Long> ownerEntityIds) {
        List<ResourceMetadata> files = resourceMetadataRepository.findByPurposeAndOwnerEntityIdInAndResourceStatus(
                purpose, ownerEntityIds, ResourceStatus.PERMANENT);
        resourceMetadataRepository.deleteAll(files);
        files.forEach(file -> applicationEventPublisher.publishEvent(new StoredFileRemovedEvent(file.getKey())));
    }
}
