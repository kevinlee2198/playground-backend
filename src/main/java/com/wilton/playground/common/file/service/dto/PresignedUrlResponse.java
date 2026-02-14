package com.wilton.playground.common.file.service.dto;

public record PresignedUrlResponse(String url, String key, Long resourceId) {}
