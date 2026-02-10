package com.wilton.playground.common.file.repository;

import com.wilton.playground.common.file.domain.ResourceMetadata;
import com.wilton.playground.common.file.domain.ResourceOwnerType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResourceMetadataRepository extends JpaRepository<ResourceMetadata, Long> {
    List<ResourceMetadata> findByOwnerTypeAndOwnerEntityId(ResourceOwnerType ownerType, Long ownerEntityId);
}
