package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;

public record ConfirmGameMediaUploadInputGraphQLDto(@NotNull Long resourceId) {}
