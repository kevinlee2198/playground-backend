package com.wilton.playground.resource.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record RequestUploadInputGraphQLDto(
        @NotBlank @Size(max = 255) String filename,
        @NotBlank @Size(max = 127) String mimeType,
        @Positive long size,
        @NotNull UploadContextInputGraphQLDto context) {}
