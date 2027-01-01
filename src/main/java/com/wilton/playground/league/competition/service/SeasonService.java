package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.dto.GamesOfFilter;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface SeasonService {

    Season createSeason(CreateSeasonRequest request, PlaygroundPrincipal principal);

    Optional<Season> findCreatedSeason(CreateSeasonRequest request, PlaygroundPrincipal principal);

    Season updateSeason(UpdateSeasonRequest request, PlaygroundPrincipal principal);

    Season setSeasonStatus(Long seasonId, SeasonStatus status, PlaygroundPrincipal principal);

    List<Long> findSeasonIdsDueForCompletion(Instant now);

    boolean autoCompleteSeason(Long seasonId, Instant now);

    List<Long> findGameIdsWithAnUnansweredScore(Instant now);

    void deleteSeason(Long seasonId, PlaygroundPrincipal principal);

    Map<SeasonQuestion, Boolean> can(Set<SeasonQuestion> questions, PlaygroundPrincipal principal);

    Season requireById(Long seasonId);

    Optional<Season> findInLeague(Long seasonId, Long leagueId);

    Window<Season> findByLeaguePaged(Long leagueId, SeasonStatus status, Scrollable scrollable);

    Map<Long, Season> findCurrentByLeagues(Collection<Long> leagueIds);

    Window<Game> findGamesForSeason(
            Long seasonId, Long leagueId, GamesOfFilter filter, Scrollable scrollable, PlaygroundPrincipal principal);
}
