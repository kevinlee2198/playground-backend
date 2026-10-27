package com.wilton.playground.core.service;

import java.util.Set;

/**
 * Supplies the leagues a user administers, so game authorization can grant league admins manager
 * rights on their leagues' games. Defined in core and implemented by the leagues module (which
 * owns league membership), keeping the module dependency pointing league → core.
 */
public interface GameLeagueAccessLookup {

    /**
     * Leagues the user administers: active league ADMIN membership OR active admin of the league's
     * organization (the {@code league_admin} derived role in {@code derived_roles_league.yaml}).
     */
    Set<Long> loadAdminLeagueIds(Long userId);
}
