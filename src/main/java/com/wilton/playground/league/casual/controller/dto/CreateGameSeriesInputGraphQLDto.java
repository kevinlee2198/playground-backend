package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.HasPlaceInput;
import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public record CreateGameSeriesInputGraphQLDto(
        Long groupId,
        String name,
        WeeklyRecurrenceInputGraphQLDto recurrence,
        LocalDateTime dtstart,
        Integer durationMinutes,
        @Valid PlaceInputGraphQLDto place,
        @Size(max = 50) String court,
        GameSportInputGraphQLDto gameDefaults,
        Integer maxParticipants)
        implements HasPlaceInput {}
