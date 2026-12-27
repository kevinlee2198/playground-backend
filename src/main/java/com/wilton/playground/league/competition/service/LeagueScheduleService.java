package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import java.time.LocalDateTime;
import java.util.List;

public interface LeagueScheduleService {

    Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal);

    CreateScheduledGamesServiceResult createScheduledGames(
            List<CreateScheduledGameRequest> requests, PlaygroundPrincipal principal);

    int MAX_SCHEDULED_GAMES_BATCH = 50;

    Game rescheduleGame(Long gameId, LocalDateTime newLocalStart, PlaygroundPrincipal principal);

    Game forfeitGame(Long gameId, Long winnerTeamInstanceId, PlaygroundPrincipal principal);

    TeamInstance refreshTeamInstanceFromTeam(Long teamInstanceId, PlaygroundPrincipal principal);
}
