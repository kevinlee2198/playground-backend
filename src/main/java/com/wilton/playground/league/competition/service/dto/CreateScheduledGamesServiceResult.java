package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.core.domain.Game;
import java.util.List;

/**
 * Per-row outcome of a {@code LeagueScheduleService.createScheduledGames} call. Each row in
 * {@code results} carries the input row index so clients can correlate failures back to their
 * batch entry. Exactly one of {@code game} / {@code error} is non-null per item; a successful
 * row has {@code error == null} and vice-versa.
 */
public record CreateScheduledGamesServiceResult(List<Item> results) {

    public record Item(int rowIndex, Game game, Exception error) {}
}
