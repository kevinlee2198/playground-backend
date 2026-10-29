package com.wilton.playground.league.casual.controller.dto;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

public record WeeklyRecurrenceGraphQLDto(
        int intervalWeeks, List<DayOfWeek> byDay, LocalDate untilDate, Integer count) {}
