package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import com.wilton.playground.league.exception.SeasonEndDatePassedException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Window;

/**
 * Season CRUD + status control. Seasons are scoped to a League. {@code COMPLETED} is set either by
 * the hourly {@code SeasonAutoTransitionJob} or by an explicit admin call to
 * {@link #setSeasonStatus}.
 */
public interface SeasonService {

    Season createSeason(CreateSeasonRequest request, PlaygroundPrincipal principal);

    Season updateSeason(UpdateSeasonRequest request, PlaygroundPrincipal principal);

    /**
     * @throws SeasonEndDatePassedException when reopening ({@code COMPLETED → ACTIVE}) a season
     *     whose {@code endDate} has passed in the league timezone
     */
    Season setSeasonStatus(Long seasonId, SeasonStatus status, PlaygroundPrincipal principal);

    /**
     * Principal-free, for the auto-transition job: ids of {@code ACTIVE} seasons whose
     * {@code endDate} is before {@code now}'s date in their league's timezone. A league with an
     * unparseable timezone is logged and skipped, and seasons of an archived league are skipped.
     */
    List<Long> findSeasonIdsDueForCompletion(Instant now);

    /**
     * Principal-free, for the auto-transition job: completes the season when it is still
     * {@code ACTIVE} and due at {@code now}, publishing {@code SeasonStatusChangedEvent} with no
     * actor. Returns false (no-op) otherwise, and leaves an archived league's season as it is,
     * returning false.
     */
    boolean autoCompleteSeason(Long seasonId, Instant now);

    void deleteSeason(Long seasonId, PlaygroundPrincipal principal);

    Season requireById(Long seasonId);

    /** {@code League.season(id)}: no Cerbos call, the parent league's read gate is inherited. */
    Optional<Season> findInLeague(Long seasonId, Long leagueId);

    Window<Season> findByLeaguePaged(Long leagueId, SeasonStatus status, Scrollable scrollable);

    List<Season> findByLeaguesAndStatus(Collection<Long> leagueIds, SeasonStatus status);

    /**
     * Games scheduled under a Season, page-windowed and visibility-gated. Reuses the {@code season}
     * read policy: callers who cannot read the Season (e.g. an UNLISTED league's non-member) get an
     * empty Window rather than the schedule. {@code status} optionally filters by game status.
     */
    Window<Game> findGamesForSeason(
            Long seasonId, Long leagueId, GameStatus status, Scrollable scrollable, PlaygroundPrincipal principal);
}
