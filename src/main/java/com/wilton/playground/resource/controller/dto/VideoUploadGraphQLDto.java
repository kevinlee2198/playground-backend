package com.wilton.playground.resource.controller.dto;

import com.wilton.playground.resource.service.dto.VideoUpload;
import java.util.List;

public record VideoUploadGraphQLDto(
        Long resourceId,
        String key,
        String uploadId,
        long size,
        long partSize,
        List<StoredPartGraphQLDto> storedParts) {

    public static VideoUploadGraphQLDto from(VideoUpload upload) {
        return new VideoUploadGraphQLDto(
                upload.resourceId(),
                upload.key(),
                upload.uploadId(),
                upload.size(),
                upload.partSize(),
                upload.storedParts().stream()
                        .map(part -> new StoredPartGraphQLDto(part.partNumber(), part.size(), part.eTag()))
                        .toList());
    }
}
