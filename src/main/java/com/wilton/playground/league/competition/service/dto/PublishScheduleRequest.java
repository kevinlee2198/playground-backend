package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.SizeException;
import java.time.LocalDateTime;
import java.util.List;

public record PublishScheduleRequest(Long seasonId, Long divisionId, Place place, List<Row> games) {

    private static final int MAX_GAMES = 400;

    public record Row(Long homeTeamId, Long awayTeamId, LocalDateTime localStart, String court) {}

    public PublishScheduleRequest {
        if (games.isEmpty()) {
            throw new InputNotAcceptedException();
        }
        if (games.size() > MAX_GAMES) {
            throw new SizeException();
        }
    }

    public PublishScheduleRequest withPlace(Place newPlace) {
        return new PublishScheduleRequest(seasonId, divisionId, newPlace, games);
    }
}
