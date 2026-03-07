package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.core.SportType;

public record InvalidSportTypeError(String message, SportType expectedSportType, SportType actualSportType) {}
