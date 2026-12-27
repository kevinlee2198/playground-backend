package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import java.time.LocalDateTime;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameSeriesInputGraphQLDto(
        Long seriesId,
        Long expectedVersion,
        String name,
        ArgumentValue<WeeklyRecurrenceInputGraphQLDto> recurrence,
        LocalDateTime dtstart,
        Integer durationMinutes,
        String locationName,
        CoordinatesInputGraphQLDto locationCoordinates,
        GameSportInputGraphQLDto gameDefaults,
        Integer maxParticipants) {}
