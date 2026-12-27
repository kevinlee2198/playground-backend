package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import java.time.LocalDateTime;

public record CreateGameSeriesInputGraphQLDto(
        Long groupId,
        String name,
        WeeklyRecurrenceInputGraphQLDto recurrence,
        LocalDateTime dtstart,
        Integer durationMinutes,
        String locationName,
        CoordinatesInputGraphQLDto locationCoordinates,
        GameSportInputGraphQLDto gameDefaults,
        Integer maxParticipants) {}
