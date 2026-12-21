package com.wilton.playground.league.competition.service.dto;

import java.util.List;
import org.jspecify.annotations.Nullable;

public record CopyTeamsRequest(
        Long sourceSeasonId,
        Long targetSeasonId,
        @Nullable List<Long> teamIds,
        boolean carryCaptains,
        boolean dryRun) {}
