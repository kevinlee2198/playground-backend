package com.wilton.playground.resource.service.dto;

public record PresignedUrlResponse(String url, String key, Long resourceId) {}
