package com.wilton.playground.league.competition.service.dto;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

public record ScheduleDraftRequest(
        Long seasonId,
        Long leagueId,
        Long divisionId,
        LocalDate firstDate,
        List<LocalTime> startTimes,
        List<String> courts,
        int weeks,
        Set<LocalDate> skipDates) {}
