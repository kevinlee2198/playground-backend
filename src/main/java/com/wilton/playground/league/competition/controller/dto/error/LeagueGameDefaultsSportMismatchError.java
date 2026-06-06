package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.common.shared.SportType;

/** {@code CreateLeagueResult} member — gameDefaults branch does not match the league's sportType. */
public record LeagueGameDefaultsSportMismatchError(String message, SportType expectedSport, SportType providedSport) {}
