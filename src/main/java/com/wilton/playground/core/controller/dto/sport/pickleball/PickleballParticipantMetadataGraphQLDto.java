package com.wilton.playground.core.controller.dto.sport.pickleball;

import java.util.List;

public record PickleballParticipantMetadataGraphQLDto(int gamesWon, List<PickleballGameScoreGraphQLDto> games) {}
