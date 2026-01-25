package com.wilton.playground.user.controller.dto;

import jakarta.validation.constraints.NotNull;

public record UserSearchInputGraphQLDto(@NotNull String query) {}
