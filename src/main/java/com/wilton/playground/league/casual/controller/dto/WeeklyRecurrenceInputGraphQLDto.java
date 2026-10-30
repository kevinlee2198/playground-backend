package com.wilton.playground.league.casual.controller.dto;

import java.time.DayOfWeek;
import java.util.Set;

public record WeeklyRecurrenceInputGraphQLDto(
        Integer intervalWeeks, Set<DayOfWeek> byDay, RecurrenceEndInputGraphQLDto end) {}
