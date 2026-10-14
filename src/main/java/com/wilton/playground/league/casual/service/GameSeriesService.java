package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import java.time.LocalDate;
import java.util.List;

/**
 * Admin-managed lifecycle of recurring casual game series (PR 9 spec §2.5, §4.1–4.2). Every write
 * is Cerbos-checked on the {@code game_series} resource before any state is touched. A denied
 * non-member sees the series (or, on create, the group) as not found; a denied member gets
 * {@code InsufficientGroupRoleException}.
 */
public interface GameSeriesService {

    GameSeries createGameSeries(CreateGameSeriesRequest request, PlaygroundPrincipal principal);

    GameSeries updateGameSeries(UpdateGameSeriesRequest request, PlaygroundPrincipal principal);

    /** Idempotent: ending an already-ENDED series returns it unchanged. */
    GameSeries endGameSeries(Long seriesId, PlaygroundPrincipal principal);

    /** Adds {@code date} to the skip list; a no-op if already present or not an occurrence. */
    GameSeries addGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal);

    /** Removes {@code date} from the skip list; a no-op if absent. */
    GameSeries removeGameSeriesSkipDate(Long seriesId, LocalDate date, PlaygroundPrincipal principal);

    /**
     * The series' occurrences within {@code [from, to]} (group-timezone dates, inclusive), ascending,
     * truncated to the first {@code WeeklyRruleExpander.MAX_OCCURRENCES_PER_CALL}. Member-only — a
     * live {@code read} check, not just reliance on the parent {@code Group} resolving.
     *
     * @throws IllegalArgumentException when {@code from} is after {@code to}
     */
    List<GameSeriesOccurrence> upcomingOccurrences(
            Long seriesId, LocalDate from, LocalDate to, PlaygroundPrincipal principal);
}
