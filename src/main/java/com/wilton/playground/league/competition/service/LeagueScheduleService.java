package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.PublishScheduleRequest;

public interface LeagueScheduleService {

    Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal);

    Season publishSchedule(PublishScheduleRequest request, PlaygroundPrincipal principal);

    /** @param divisionId null for the whole season */
    Season takeBackSchedule(Long seasonId, Long divisionId, PlaygroundPrincipal principal);
}
