package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;

/**
 * The display name a user's {@code LeaguePlayer} gets when they join a league, shared by invitation accept and
 * invite-link redeem so both paths create the player the same way.
 */
final class JoiningPlayerDisplayName {

    private JoiningPlayerDisplayName() {}

    static String of(PlaygroundUserService playgroundUserService, PlaygroundPrincipal principal) {
        return playgroundUserService
                .getUser(principal.id(), principal)
                .map(PlaygroundUser::getDisplayName)
                .orElse(null);
    }
}
