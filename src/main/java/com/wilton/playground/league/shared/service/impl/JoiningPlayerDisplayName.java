package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.user.domain.PlaygroundUser;
import com.wilton.playground.user.service.PlaygroundUserService;

final class JoiningPlayerDisplayName {

    private JoiningPlayerDisplayName() {}

    static String of(PlaygroundUserService playgroundUserService, PlaygroundPrincipal principal) {
        return playgroundUserService
                .getUser(principal.id(), principal)
                .map(PlaygroundUser::getDisplayName)
                .orElse(null);
    }
}
