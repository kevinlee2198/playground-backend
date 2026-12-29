package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record GameSideScoreInputGraphQLDto(
        @NotNull Long sideId, @NotNull @Valid SideScoreInputGraphQLDto score) {}
