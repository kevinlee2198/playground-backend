package com.wilton.playground.league.casual.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.league.casual.rrule.WeeklyRecurrence;
import java.time.LocalDateTime;

public record CreateGameSeriesRequest(
        Long groupId,
        String name,
        WeeklyRecurrence recurrence,
        LocalDateTime dtstart,
        Integer durationMinutes,
        Place place,
        GameMetadataRequest gameDefaults,
        Integer maxParticipants) {

    public CreateGameSeriesRequest withPlace(Place newPlace) {
        return new CreateGameSeriesRequest(
                groupId, name, recurrence, dtstart, durationMinutes, newPlace, gameDefaults, maxParticipants);
    }
}
