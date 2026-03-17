package com.wilton.playground.core.controller.dto.sport;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record PickleballParticipantMetadataInputGraphQLDto(
        @NotNull Integer gamesWon, @NotNull List<PickleballGameScoreInputGraphQLDto> games) {}
