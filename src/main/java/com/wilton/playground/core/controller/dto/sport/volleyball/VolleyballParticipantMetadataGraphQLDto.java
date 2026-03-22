package com.wilton.playground.core.controller.dto.sport.volleyball;

import java.util.List;

public record VolleyballParticipantMetadataGraphQLDto(int setsWon, List<VolleyballSetScoreGraphQLDto> sets) {}
