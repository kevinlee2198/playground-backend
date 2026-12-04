package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.common.shared.SportType;
import java.util.List;

public record GameDefaultsRequiredError(String message, SportType sportType, List<SportType> supportedSports) {}
