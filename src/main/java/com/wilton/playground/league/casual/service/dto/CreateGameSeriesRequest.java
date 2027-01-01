package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public record CreateGameSeriesRequest(
        UUID requestId,
        Long groupId,
        String name,
        Integer everyWeeks,
        List<DayOfWeek> days,
        LocalDate firstDay,
        LocalDate lastDay,
        LocalTime startTime,
        Integer durationMinutes,
        Integer places,
        Place place,
        GameMetadataRequest gameDefaults,
        ReplacedGameSeries replaces) {

    public CreateGameSeriesRequest withPlace(Place newPlace) {
        return new CreateGameSeriesRequest(
                requestId,
                groupId,
                name,
                everyWeeks,
                days,
                firstDay,
                lastDay,
                startTime,
                durationMinutes,
                places,
                newPlace,
                gameDefaults,
                replaces);
    }
}
