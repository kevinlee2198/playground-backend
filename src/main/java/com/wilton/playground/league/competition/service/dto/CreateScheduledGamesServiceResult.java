package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.core.domain.Game;
import java.util.List;

/**
 * Per-row outcome of a {@code LeagueScheduleService.createScheduledGames} call. Each row in
 * {@code results} carries the input row index so clients can correlate failures back to their
 * batch entry.
 */
public record CreateScheduledGamesServiceResult(List<Item> results) {

    public sealed interface Item {
        int rowIndex();

        record Success(int rowIndex, Game game) implements Item {}

        record Failure(int rowIndex, Exception error) implements Item {}
    }
}
