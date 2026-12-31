package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import java.time.LocalDateTime;

public record ScheduleDraftGame(LeagueTeam homeTeam, LeagueTeam awayTeam, LocalDateTime localStart, String court) {}
