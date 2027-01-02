package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.LogLeagueGameRequest;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.PublishScheduleRequest;
import java.time.LocalDate;
import java.util.List;

public interface LeagueScheduleService {

    Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal);

    Game addPlayedGame(LogLeagueGameRequest request, PlaygroundPrincipal principal);

    Season publishSchedule(PublishScheduleRequest request, PlaygroundPrincipal principal);

    Season takeBackSchedule(Long seasonId, Long divisionId, PlaygroundPrincipal principal);

    Season cancelGames(List<Long> gameIds, String reason, PlaygroundPrincipal principal);

    Season moveGames(List<Long> gameIds, LocalDate toDate, PlaygroundPrincipal principal);
}
