package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.api.geo.converter.PlaceInputs;
import com.wilton.playground.league.competition.service.dto.ScheduleDraftRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record ScheduleDraftInputGraphQLDto(
        Long divisionId,
        LocalDate firstDate,
        @NotEmpty @Size(max = 8) List<LocalTime> startTimes,
        @Size(max = 12) List<@Size(max = 50) String> courts,
        @Max(20) Integer weeks,
        Set<LocalDate> skipDates) {

    public ScheduleDraftRequest toRequest(SeasonGraphQLDto season) {
        List<String> namedCourts = courts.stream()
                .map(PlaceInputs::toCourt)
                .filter(Objects::nonNull)
                .toList();
        return new ScheduleDraftRequest(
                season.getId(), season.getLeagueId(), divisionId, firstDate, startTimes, namedCourts, weeks, skipDates);
    }
}
