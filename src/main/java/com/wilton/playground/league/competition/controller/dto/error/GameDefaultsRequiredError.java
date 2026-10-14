package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.common.shared.SportType;
import java.util.List;

/** {@code CreateLeagueResult} member — schedulable sport created without required gameDefaults. */
public record GameDefaultsRequiredError(String message, SportType sportType, List<SportType> supportedSports) {}
