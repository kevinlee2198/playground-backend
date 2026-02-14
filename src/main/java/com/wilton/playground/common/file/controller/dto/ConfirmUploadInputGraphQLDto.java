package com.wilton.playground.common.file.controller.dto;

import jakarta.validation.constraints.NotNull;

public record ConfirmUploadInputGraphQLDto(@NotNull Long resourceId) {}
