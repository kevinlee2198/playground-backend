package com.wilton.playground.league.casual.controller.dto;

import java.time.DayOfWeek;
import java.util.List;

public record WeeklyRecurrenceInputGraphQLDto(
        Integer intervalWeeks, List<DayOfWeek> byDay, RecurrenceEndInputGraphQLDto end) {}
