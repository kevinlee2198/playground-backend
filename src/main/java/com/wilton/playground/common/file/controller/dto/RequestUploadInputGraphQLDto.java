package com.wilton.playground.common.file.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record RequestUploadInputGraphQLDto(
        @NotBlank String filename,
        @NotBlank String mimeType,
        long size,
        @NotNull UploadContextInputGraphQLDto context) {}
