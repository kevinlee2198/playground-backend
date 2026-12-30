package com.wilton.playground.core.domain;

import org.springframework.test.util.ReflectionTestUtils;

public final class LeagueOfGame {

    private LeagueOfGame() {}

    public static void setLeagueId(Game game, Long leagueId) {
        ReflectionTestUtils.setField(game, "leagueId", leagueId);
    }
}
