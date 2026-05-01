package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.league.competition.controller.dto.CreateScheduledGameResult;

/**
 * Input to a league schedule mutation is structurally valid but semantically inconsistent — e.g.
 * home and away team are the same, the supplied season does not belong to the supplied league, or
 * a team is not part of the season. Carries a human-readable {@code message} only; clients should
 * surface it directly rather than parse it.
 */
public record InvalidScheduleInputError(String message) implements CreateScheduledGameResult {}
