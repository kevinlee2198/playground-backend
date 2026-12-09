package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameVisibility;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

final class LoggedGameRules {

    static final Set<GameVisibility> ALLOWED_VISIBILITIES =
            Collections.unmodifiableSet(EnumSet.of(GameVisibility.PUBLIC, GameVisibility.PRIVATE));
    static final int MAX_DESCRIPTION_LENGTH = 1000;

    private LoggedGameRules() {}
}
