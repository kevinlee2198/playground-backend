package com.wilton.playground.league.competition.service.dto;

import java.util.List;

public record CopyTeamsRequest(
        Long sourceSeasonId, Long targetSeasonId, List<Long> teamIds, boolean carryCaptains, boolean dryRun) {}
