package com.wilton.playground.resource.controller.dto;

import jakarta.validation.constraints.NotNull;

public record DeleteResourceInputGraphQLDto(@NotNull Long resourceId) {}
