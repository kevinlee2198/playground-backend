package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.common.api.geo.dto.PlaceInputGraphQLDto;
import com.wilton.playground.core.controller.dto.GameSportInputGraphQLDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameSeriesInputGraphQLDto(
        Long seriesId,
        ArgumentValue<String> name,
        LocalTime startTime,
        Integer durationMinutes,
        ArgumentValue<Integer> places,
        ArgumentValue<@Valid PlaceInputGraphQLDto> place,
        ArgumentValue<@Size(max = 50) String> court,
        GameSportInputGraphQLDto gameDefaults) {}
