package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.domain.GameKind;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

public record LogLeagueGameRequest(
        UUID requestId,
        Long seasonId,
        Long homeTeamId,
        Long awayTeamId,
        LocalDate date,
        LocalDateTime localStart,
        Place place,
        GameKind kind,
        Result result) {

    public LogLeagueGameRequest {
        kind = Objects.requireNonNullElse(kind, GameKind.REGULAR);
    }

    public sealed interface Result {}

    public record Score(int home, int away) implements Result {}

    /** Without a winner both teams forfeited. */
    public record Forfeit(Long winnerTeamId) implements Result {}

    public LogLeagueGameRequest withPlace(Place newPlace) {
        return new LogLeagueGameRequest(
                requestId, seasonId, homeTeamId, awayTeamId, date, localStart, newPlace, kind, result);
    }
}
