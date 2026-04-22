package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import java.util.List;

/**
 * Season CRUD + status control. Seasons are scoped to a League. Terminal {@code COMPLETED} state
 * is set either by the Quartz {@code SeasonAutoTransitionJob} (PR 12) or by an explicit admin
 * call to {@link #setSeasonStatus}.
 */
public interface SeasonService {

    Season createSeason(CreateSeasonRequest request, PlaygroundPrincipal principal);

    Season updateSeason(UpdateSeasonRequest request, PlaygroundPrincipal principal);

    Season setSeasonStatus(Long seasonId, SeasonStatus status, PlaygroundPrincipal principal);

    void deleteSeason(Long seasonId, PlaygroundPrincipal principal);

    Season requireById(Long seasonId);

    List<Season> findByLeague(Long leagueId, SeasonStatus status);

    org.springframework.data.domain.Window<Season> findByLeaguePaged(
            Long leagueId, SeasonStatus status, com.wilton.playground.common.domain.Scrollable scrollable);

    java.util.Optional<Season> findCurrentSeason(Long leagueId);

    List<Season> findByLeaguesAndStatus(java.util.Collection<Long> leagueIds, SeasonStatus status);
}
