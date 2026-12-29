package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import java.time.LocalDateTime;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameSeriesRequest(
        Long seriesId,
        Long expectedVersion,
        String name,
        ArgumentValue<WeeklyRecurrence> recurrence,
        LocalDateTime dtstart,
        Integer durationMinutes,
        ArgumentValue<Place> place,
        ArgumentValue<String> court,
        GameMetadataRequest gameDefaults,
        Integer maxParticipants) {

    public UpdateGameSeriesRequest withPlace(ArgumentValue<Place> newPlace) {
        return new UpdateGameSeriesRequest(
                seriesId,
                expectedVersion,
                name,
                recurrence,
                dtstart,
                durationMinutes,
                newPlace,
                court,
                gameDefaults,
                maxParticipants);
    }
}
