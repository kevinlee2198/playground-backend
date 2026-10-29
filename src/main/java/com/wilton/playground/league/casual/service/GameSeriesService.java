package com.wilton.playground.league.casual.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GameSeries;
import com.wilton.playground.league.casual.domain.GameSeriesStatus;
import com.wilton.playground.league.casual.service.dto.CreateGameSeriesRequest;
import com.wilton.playground.league.casual.service.dto.GameSeriesOccurrence;
import com.wilton.playground.league.casual.service.dto.SeriesDate;
import com.wilton.playground.league.casual.service.dto.UpdateGameSeriesRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Window;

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

    /**
     * Batch lookup of specific occurrences (the #12 / #13 notifications' live {@code occurrence}
     * link). Only series the principal may read, the same member-only check as
     * {@link #upcomingOccurrences}. A key is absent when its series is unreadable or missing, or when
     * the date is neither a rule occurrence nor materialized.
     */
    Map<SeriesDate, GameSeriesOccurrence> findOccurrences(Collection<SeriesDate> keys, PlaygroundPrincipal principal);

    /**
     * Principal-free (the caller authorizes), for the group calendar feed: the not-yet-materialized
     * occurrences of the group's {@code ACTIVE} series that overlap {@code [from, to]} — ending after
     * {@code from}, starting at or before {@code to}. Materialized dates are left out wherever their game
     * now sits (the feed reads them as games); skipped dates are kept. Unordered. A series whose stored
     * rule no longer validates is logged and omitted. Each series is capped per {@code WeeklyRruleExpander}, which can
     * truncate a daily rule over windows longer than about 98 days.
     */
    List<GameSeriesOccurrence> expandAllSeriesInWindow(Long groupId, String timezone, Instant from, Instant to);

    /** {@code Group.series(id)}: no Cerbos call, the parent group's read gate is inherited. */
    Optional<GameSeries> findInGroup(Long seriesId, Long groupId);

    /** Principal-free, for the scheduled jobs: ids of every {@code ACTIVE} series. */
    List<Long> findActiveSeriesIds();

    /** {@code Group.gameSeries}: a live {@code list} check; non-members get an empty window. */
    Window<GameSeries> findForGroup(
            Long groupId, GameSeriesStatus status, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * Batch lookup for {@code Game.sourceSeries} / {@code Game.sourceOccurrence}: only series whose
     * group the principal may read, keyed by id. One Cerbos check per distinct group.
     */
    Map<Long, GameSeries> findReadableByIds(Collection<Long> seriesIds, PlaygroundPrincipal principal);
}
