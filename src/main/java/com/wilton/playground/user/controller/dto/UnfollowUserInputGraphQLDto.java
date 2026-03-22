package com.wilton.playground.user.controller.dto;

import jakarta.validation.constraints.NotEmpty;

public record UnfollowUserInputGraphQLDto(@NotEmpty String userId) {}
