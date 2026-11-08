package com.wilton.playground.resource.service.dto;

import java.util.List;

public record PresignedUrlResponse(String url, List<UploadHeader> headers, String key, Long resourceId) {}
