package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.Size;

public record CancelGameInputGraphQLDto(
        Long gameId, @Size(max = 1000) String reason) {}
