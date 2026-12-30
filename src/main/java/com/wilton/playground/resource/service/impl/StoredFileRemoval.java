package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.domain.ResourceMetadata;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.HeldFiles;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

@Component
class StoredFileRemoval {

    private final ResourceMetadataRepository resourceMetadataRepository;
    private final HeldFiles heldFiles;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    StoredFileRemoval(
            ResourceMetadataRepository resourceMetadataRepository,
            HeldFiles heldFiles,
            ApplicationEventPublisher applicationEventPublisher) {
        this.resourceMetadataRepository = resourceMetadataRepository;
        this.heldFiles = heldFiles;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    void remove(Collection<ResourceMetadata> files) {
        if (files.isEmpty()) {
            return;
        }
        // Hibernate has queued the delete of a row that refers to the file's, and a bulk delete does not send it.
        resourceMetadataRepository.flush();
        resourceMetadataRepository.deleteAllByIdInBatch(
                files.stream().map(ResourceMetadata::getId).toList());

        List<String> keys = files.stream().map(ResourceMetadata::getKey).toList();
        Set<String> held = heldFiles.heldAmong(keys);
        keys.stream()
                .filter(key -> !held.contains(key))
                .forEach(key -> applicationEventPublisher.publishEvent(new StoredFileRemovedEvent(key)));
    }
}
