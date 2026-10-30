package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.geo.dto.CoordinatesInputGraphQLDto;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.shared.controller.dto.GameDefaultsInputGraphQLDto;
import java.time.Instant;

public record CreateGameSeriesInputGraphQLDto(
        Long groupId,
        String name,
        WeeklyRecurrenceInputGraphQLDto recurrence,
        Instant dtstart,
        Integer durationMinutes,
        String locationName,
        CoordinatesInputGraphQLDto locationCoordinates,
        SportType sportType,
        GameDefaultsInputGraphQLDto gameDefaults,
        Integer maxParticipants) {}
