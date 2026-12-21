package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.service.dto.ArchivedLeague;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.LeagueArchivePreview;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Window;

public interface LeagueService {

    League createLeague(CreateLeagueRequest request, PlaygroundPrincipal principal);

    League updateLeague(UpdateLeagueRequest request, PlaygroundPrincipal principal);

    ArchivedLeague archiveLeague(Long leagueId, PlaygroundPrincipal principal);

    Optional<League> resolveByIdOrSlug(String idOrSlug, PlaygroundPrincipal principal);

    League requireById(Long leagueId);

    List<League> findAllByIds(Collection<Long> leagueIds);

    List<League> findReadableByIds(Collection<Long> leagueIds, PlaygroundPrincipal principal);

    Set<Long> readableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal);

    Set<Long> administrableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal);

    Map<Long, LeagueArchivePreview> archivePreviews(Set<Long> leagueIds, PlaygroundPrincipal principal);

    Window<League> searchPublicLeagues(@Nullable String nameContains, SportType sportType, Scrollable scrollable);

    Window<League> findByOrganization(Long organizationId, PlaygroundPrincipal principal, Scrollable scrollable);

    Window<League> findMyLeagues(PlaygroundPrincipal principal, LeagueRole role, Scrollable scrollable);
}
