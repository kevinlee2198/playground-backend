package com.wilton.playground.resource.controller.dto;

import jakarta.validation.constraints.NotNull;

public record RequestUploadInputGraphQLDto(
        String filename,
        String mimeType,
        long size,
        @NotNull UploadContextInputGraphQLDto context) {}
