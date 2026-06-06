package com.wilton.playground.league.competition.controller.dto;

public record ReportGameResultWithScoreInputGraphQLDto(Long gameId, SportScoreInputGraphQLDto scores) {}
