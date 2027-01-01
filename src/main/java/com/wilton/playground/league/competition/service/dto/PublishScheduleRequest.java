package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.util.Counts;
import java.time.LocalDateTime;
import java.util.List;

public record PublishScheduleRequest(Long seasonId, Long divisionId, Place place, List<Row> games) {

    private static final int MAX_GAMES = 400;

    public record Row(Long homeTeamId, Long awayTeamId, LocalDateTime localStart, String court) {}

    public PublishScheduleRequest {
        Counts.requireOneTo(MAX_GAMES, games.size());
    }

    public PublishScheduleRequest withPlace(Place newPlace) {
        return new PublishScheduleRequest(seasonId, divisionId, newPlace, games);
    }
}
