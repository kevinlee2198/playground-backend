package com.wilton.playground.resource.service.impl;

import com.wilton.playground.resource.domain.ResourceStatus;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.repository.ResourceMetadataRepository;
import com.wilton.playground.resource.service.FileRemoval;
import java.util.Collection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class FileRemovalImpl implements FileRemoval {

    private final ResourceMetadataRepository resourceMetadataRepository;
    private final StoredFileRemoval storedFileRemoval;

    @Autowired
    FileRemovalImpl(ResourceMetadataRepository resourceMetadataRepository, StoredFileRemoval storedFileRemoval) {
        this.resourceMetadataRepository = resourceMetadataRepository;
        this.storedFileRemoval = storedFileRemoval;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void removeAllOf(UploadPurpose purpose, Collection<Long> ownerEntityIds) {
        storedFileRemoval.remove(resourceMetadataRepository.findByPurposeAndOwnerEntityIdInAndResourceStatus(
                purpose, ownerEntityIds, ResourceStatus.PERMANENT));
    }
}
