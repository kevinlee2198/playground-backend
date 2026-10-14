package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.league.shared.controller.dto.GameDefaultsInputGraphQLDto;
import java.time.Instant;

public record UpdateGameSeriesInputGraphQLDto(
        Long seriesId,
        Long expectedVersion,
        String name,
        String rrule,
        Instant dtstart,
        Integer durationMinutes,
        String locationName,
        CoordinatesInputGraphQLDto locationCoordinates,
        GameDefaultsInputGraphQLDto gameDefaults,
        Integer maxParticipants) {}
