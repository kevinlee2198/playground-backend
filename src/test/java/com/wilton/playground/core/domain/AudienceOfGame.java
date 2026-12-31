package com.wilton.playground.core.domain;

import com.wilton.playground.common.shared.GameVisibility;
import org.springframework.test.util.ReflectionTestUtils;

public final class AudienceOfGame {

    private AudienceOfGame() {}

    public static void setAudience(Game game, GameVisibility audience) {
        ReflectionTestUtils.setField(game, "audience", audience);
    }
}
