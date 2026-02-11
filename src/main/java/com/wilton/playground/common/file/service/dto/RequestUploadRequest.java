package com.wilton.playground.common.file.service.dto;

import com.wilton.playground.common.file.domain.ResourceOwnerType;
import com.wilton.playground.common.file.domain.ResourceStorageType;

public record RequestUploadRequest(
        ResourceOwnerType ownerType,
        String ownerEntityId,
        String filename,
        String mimeType,
        long size,
        ResourceStorageType storageType) {}
