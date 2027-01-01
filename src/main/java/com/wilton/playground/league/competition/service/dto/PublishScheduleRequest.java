package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import java.time.LocalDateTime;
import java.util.List;

/** @param divisionId null for the whole season */
public record PublishScheduleRequest(Long seasonId, Long divisionId, Place place, List<Row> games) {

    public record Row(Long homeTeamId, Long awayTeamId, LocalDateTime localStart, String court) {}

    public PublishScheduleRequest withPlace(Place newPlace) {
        return new PublishScheduleRequest(seasonId, divisionId, newPlace, games);
    }
}
