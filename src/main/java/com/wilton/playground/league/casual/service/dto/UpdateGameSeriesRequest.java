package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import java.time.LocalTime;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameSeriesRequest(
        Long seriesId,
        ArgumentValue<String> name,
        LocalTime startTime,
        Integer durationMinutes,
        ArgumentValue<Integer> places,
        ArgumentValue<Place> place,
        ArgumentValue<String> court,
        GameMetadataRequest gameDefaults) {

    public UpdateGameSeriesRequest withPlace(ArgumentValue<Place> newPlace) {
        return new UpdateGameSeriesRequest(
                seriesId, name, startTime, durationMinutes, places, newPlace, court, gameDefaults);
    }
}
