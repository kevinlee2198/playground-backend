package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.common.shared.SportType;

public record GameDefaultsSportMismatchError(String message, SportType expectedSport, SportType providedSport) {}
