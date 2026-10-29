package com.wilton.playground.league.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Per-attribute loaders for league/casual role data that authorization layers (e.g. Cerbos)
 * attach to the request {@link PlaygroundPrincipal}.
 *
 * <p>Design note: this replaces the previous bulk {@code PrincipalAttributeContributor#contribute}
 * contract. Because the four attributes below are loaded from independent repositories and most
 * endpoints only need one, exposing them as individual loaders lets callers lazily materialise
 * (and memoise via {@link PlaygroundPrincipal#getAttribute(String, Supplier)})
 * only what each authorization site actually requires.
 *
 * <p>Typical usage from a Cerbos-enriching service:
 * <pre>{@code
 * Map<Long, LeagueRole> roles = principal.getAttribute(
 *     LeaguePrincipalAttributeKeys.LEAGUE_ROLES,
 *     () -> leagueAttrs.loadLeagueRoles(principal.id()));
 * }</pre>
 *
 * <p>There is no common cross-module attribute semantic, so {@code common/} does not define a
 * generic contributor interface. Each module owns its typed loader contract.
 */
public interface LeaguePrincipalAttributes {

    /** Attribute keys used with {@link PlaygroundPrincipal#getAttribute}. */
    String ATTR_ORG_ADMIN_IDS = "league.orgAdminIds";

    String ATTR_LEAGUE_ROLES = "league.leagueRoles";
    String ATTR_GROUP_ROLES = "league.groupRoles";
    String ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS = "league.captainOfLeagueTeamIds";

    /** {@code ConcurrentMap<Long, Boolean>} of league id to the memoised Cerbos {@code league:read} verdict. */
    String ATTR_READABLE_LEAGUES = "league.readableLeagues";

    /**
     * {@code ConcurrentMap<Long, Boolean>} of league id to the memoised Cerbos {@code league_membership:list_departed}
     * verdict.
     */
    String ATTR_DEPARTED_VISIBLE_LEAGUES = "league.departedVisibleLeagues";

    /**
     * {@code ConcurrentMap<Long, CompletableFuture<LeagueGameCapabilities>>} of game id to the single-flight league
     * capability flags behind {@code Game.viewerCan}.
     */
    String ATTR_LEAGUE_GAME_CAPABILITIES = "league.gameCapabilities";

    /** Organization IDs where the user is an active (non-departed) admin. */
    Set<Long> loadOrgAdminIds(Long userId);

    /** Active league memberships, keyed by leagueId. */
    Map<Long, LeagueRole> loadLeagueRoles(Long userId);

    /** Active group memberships, keyed by groupId. */
    Map<Long, GroupRole> loadGroupRoles(Long userId);

    /** League team IDs the user currently captains. */
    Set<Long> loadCaptainOfLeagueTeamIds(Long userId);
}
