package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;

public record TennisSetInputGraphQLDto(@NotNull Integer games, Integer tiebreakPoints) {}
