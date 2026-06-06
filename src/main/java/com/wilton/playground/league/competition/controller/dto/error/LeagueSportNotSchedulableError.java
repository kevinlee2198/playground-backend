package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResult;
import java.util.List;

/**
 * {@code CreateScheduledGameResult} member — the league's sport (SOFTBALL/SWIM) has no
 * {@code *GameMetadata} entity and thus no {@code League.gameDefaults}, so games cannot be
 * scheduled via the league API.
 */
public record LeagueSportNotSchedulableError(
        String message, Long leagueId, SportType sportType, List<SportType> supportedSports)
        implements CreateScheduledGameResult {}
