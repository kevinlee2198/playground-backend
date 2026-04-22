package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface LeagueService {

    /**
     * Atomic creation: League row inserted → LeagueChatRoom provisioned → creator added as
     * league admin and chat-room admin → {@code LeagueCreatedEvent} published. Any step
     * failing rolls the whole transaction back.
     */
    League createLeague(CreateLeagueRequest request, PlaygroundPrincipal principal);

    League updateLeague(UpdateLeagueRequest request, PlaygroundPrincipal principal);

    League archiveLeague(Long leagueId, PlaygroundPrincipal principal);

    /**
     * Resolves by numeric id, by plain slug (rare — ambiguous across Orgs), or by
     * {@code orgSlug/leagueSlug}. Applies Gap 14 visibility guard: returns empty for UNLISTED
     * Leagues to anonymous callers.
     */
    Optional<League> resolveByIdOrSlug(String idOrSlug, PlaygroundPrincipal principal);

    League requireById(Long leagueId);

    /** Batch lookup. Used by batch mappings for Game.league / Season.league etc. */
    List<League> findAllByIds(Collection<Long> leagueIds);

    /** Discovery — PUBLIC + ACTIVE leagues, optionally filtered by name or sport. */
    Window<League> searchPublicLeagues(String nameContains, SportType sportType, Scrollable scrollable);

    /** Organization-scoped listing — returns all statuses; callers can post-filter. */
    Window<League> findByOrganization(Long organizationId, Scrollable scrollable);

    /** Leagues where the current principal has an active membership. */
    Window<League> findMyLeagues(PlaygroundPrincipal principal, LeagueRole role, Scrollable scrollable);
}
