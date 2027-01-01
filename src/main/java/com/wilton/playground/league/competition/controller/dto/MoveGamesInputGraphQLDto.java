package com.wilton.playground.league.competition.controller.dto;

import java.time.LocalDate;
import java.util.List;

public record MoveGamesInputGraphQLDto(List<Long> gameIds, LocalDate toDate) {}
