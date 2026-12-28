package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameSeriesInputGraphQLDto(
        Long seriesId,
        Long expectedVersion,
        String name,
        ArgumentValue<WeeklyRecurrenceInputGraphQLDto> recurrence,
        LocalDateTime dtstart,
        Integer durationMinutes,
        ArgumentValue<@Valid PlaceInputGraphQLDto> place,
        ArgumentValue<@Size(max = 50) String> court,
        GameSportInputGraphQLDto gameDefaults,
        Integer maxParticipants) {}
