package com.wilton.playground.core.controller.dto.sport;

import java.util.List;

public record PickleballParticipantMetadataGraphQLDto(int gamesWon, List<PickleballGameScoreGraphQLDto> games) {}
