package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public record ResolveUrlInputGraphQLDto(
        @NotEmpty String url, @NotNull Long gameId) {}
