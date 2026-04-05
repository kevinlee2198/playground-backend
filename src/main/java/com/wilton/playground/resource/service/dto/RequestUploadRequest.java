package com.wilton.playground.resource.service.dto;

import com.wilton.playground.resource.domain.ResourceOwnerType;
import com.wilton.playground.resource.domain.ResourceStorageType;

public record RequestUploadRequest(
        ResourceOwnerType ownerType,
        String ownerEntityId,
        String filename,
        String mimeType,
        long size,
        ResourceStorageType storageType) {}
