package com.wilton.playground.league.competition.controller.dto;

import java.util.List;

public record CopyTeamsFromPreviousSeasonInputGraphQLDto(
        Long sourceSeasonId, Long targetSeasonId, List<Long> teamIds, Boolean carryCaptains, Boolean dryRun) {}
