package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.common.shared.SportType;
import java.util.List;

/** {@code CreateLeagueResult} member — SOFTBALL/SWIM league created with disallowed gameDefaults. */
public record LeagueGameDefaultsNotSupportedError(
        String message, SportType sportType, List<SportType> unsupportedSports) {}
