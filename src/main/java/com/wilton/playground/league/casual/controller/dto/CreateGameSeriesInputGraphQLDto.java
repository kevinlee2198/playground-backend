package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record CreateGameSeriesInputGraphQLDto(
        @NotNull UUID requestId,
        Long groupId,
        String name,
        @Max(2) Integer everyWeeks,
        @NotEmpty List<DayOfWeek> days,
        LocalDate firstDay,
        LocalDate lastDay,
        LocalTime startTime,
        Integer durationMinutes,
        Integer places,
        @Valid PlaceInputGraphQLDto place,
        @Size(max = 50) String court,
        GameSportInputGraphQLDto gameDefaults)
        implements HasPlaceInput {}
