package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public record AddGameMediaLinkInputGraphQLDto(
        @NotEmpty String url, @NotNull Long gameId) {}
