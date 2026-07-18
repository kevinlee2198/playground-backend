package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Window;

/**
 * Season CRUD + status control. Seasons are scoped to a League. Terminal {@code COMPLETED} state
 * is set either by the Quartz {@code SeasonAutoTransitionJob} or by an explicit admin call to
 * {@link #setSeasonStatus}.
 */
public interface SeasonService {

    Season createSeason(CreateSeasonRequest request, PlaygroundPrincipal principal);

    Season updateSeason(UpdateSeasonRequest request, PlaygroundPrincipal principal);

    Season setSeasonStatus(Long seasonId, SeasonStatus status, PlaygroundPrincipal principal);

    void deleteSeason(Long seasonId, PlaygroundPrincipal principal);

    Season requireById(Long seasonId);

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
