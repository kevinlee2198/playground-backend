package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Set;

/**
 * Supplies the groups a person belongs to and the leagues and groups they run, so that game authorization can let
 * members read their group's PRIVATE games and administrators manage the games. Defined in core and implemented by the
 * leagues module, which owns membership, so that the modules depend league → core.
 */
public interface GameCommunityAccessLookup {

    /** Remembers what it read on the principal, so a request that asks again does not read again. */
    CommunityAccess load(PlaygroundPrincipal principal);

    /**
     * @param memberGroupIds groups the person is in, with any role
     * @param adminGroupIds groups the person is an administrator of
     * @param adminLeagueIds leagues the person is an administrator of, or whose organization they are one of
     * @param scorekeeperLeagueIds leagues the person is a scorekeeper of and not an administrator
     */
    record CommunityAccess(
            Set<Long> memberGroupIds,
            Set<Long> adminGroupIds,
            Set<Long> adminLeagueIds,
            Set<Long> scorekeeperLeagueIds) {

        public CommunityAccess {
            memberGroupIds = Set.copyOf(memberGroupIds);
            adminGroupIds = Set.copyOf(adminGroupIds);
            adminLeagueIds = Set.copyOf(adminLeagueIds);
            scorekeeperLeagueIds = Set.copyOf(scorekeeperLeagueIds);
        }
    }
}
