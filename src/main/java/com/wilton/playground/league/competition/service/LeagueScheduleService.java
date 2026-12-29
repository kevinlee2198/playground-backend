package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import java.util.List;

public interface LeagueScheduleService {

    Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal);

    CreateScheduledGamesServiceResult createScheduledGames(
            List<CreateScheduledGameRequest> requests, PlaygroundPrincipal principal);

    int MAX_SCHEDULED_GAMES_BATCH = 50;

    Game forfeitGame(Long gameId, Long winnerSideId, PlaygroundPrincipal principal);

    GameSide refreshTeamInstanceFromTeam(Long teamInstanceId, PlaygroundPrincipal principal);
}
