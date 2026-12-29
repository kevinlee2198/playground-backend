package com.wilton.playground.resource.service.dto;

import java.util.List;

public record VideoUpload(
        Long resourceId, String key, String uploadId, long size, long partSize, List<StoredPart> storedParts) {}
