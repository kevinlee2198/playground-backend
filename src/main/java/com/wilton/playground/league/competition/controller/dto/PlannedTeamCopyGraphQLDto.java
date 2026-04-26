package com.wilton.playground.league.competition.controller.dto;

import java.util.List;

public record PlannedTeamCopyGraphQLDto(
        Long sourceTeamId, String name, String color, Long captainUserId, List<Long> rosterPlayerIds) {}
