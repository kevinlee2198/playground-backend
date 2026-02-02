package com.wilton.playground.core.controller.dto.sport;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record TennisParticipantMetadataInputGraphQLDto(
        @NotNull Integer setsWon, @NotNull List<TennisSetScoreInputGraphQLDto> sets) {}
