package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record SaveGameScoreInputGraphQLDto(
        @NotNull Long gameId,
        @NotNull @Size(min = 2, max = 2) List<@Valid GameSideScoreInputGraphQLDto> sides) {}
