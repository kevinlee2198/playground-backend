package com.wilton.playground.core.controller.dto.sport.volleyball;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public record VolleyballParticipantMetadataInputGraphQLDto(
        int setsWon, @NotNull List<VolleyballSetScoreInputGraphQLDto> sets) {}
