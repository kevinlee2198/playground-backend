package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.GameDefaultsInputGraphQLDto;
import java.time.Instant;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameSeriesInputGraphQLDto(
        Long seriesId,
        Long expectedVersion,
        String name,
        ArgumentValue<WeeklyRecurrenceInputGraphQLDto> recurrence,
        Instant dtstart,
        Integer durationMinutes,
        String locationName,
        CoordinatesInputGraphQLDto locationCoordinates,
        GameDefaultsInputGraphQLDto gameDefaults,
        Integer maxParticipants) {}
