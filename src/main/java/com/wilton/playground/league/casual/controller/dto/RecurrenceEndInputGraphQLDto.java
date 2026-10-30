package com.wilton.playground.league.casual.controller.dto;

import java.time.LocalDate;

/** {@code @oneOf}: exactly one of the two is non-null. */
public record RecurrenceEndInputGraphQLDto(LocalDate untilDate, Integer count) {}
