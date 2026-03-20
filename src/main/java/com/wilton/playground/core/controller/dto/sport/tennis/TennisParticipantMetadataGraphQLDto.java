package com.wilton.playground.core.controller.dto.sport.tennis;

import java.util.List;

public record TennisParticipantMetadataGraphQLDto(int setsWon, List<TennisSetScoreGraphQLDto> sets) {}
