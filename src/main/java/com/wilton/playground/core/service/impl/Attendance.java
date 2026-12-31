package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import java.time.Duration;
import java.time.Instant;

record Attendance(boolean coming, boolean lastDay, Integer places, long playing, long waiting) {

    private static final Duration NOBODY_MOVES_UP_FOR = Duration.ofDays(1);

    static Attendance of(Game game, Instant now, long playing, long waiting) {
        return new Attendance(
                ComingGames.isComing(game, now),
                !now.isBefore(game.getStartDate().minus(NOBODY_MOVES_UP_FOR)),
                game.getPlaces(),
                playing,
                waiting);
    }

    Attendance withOneMorePlaying() {
        return new Attendance(coming, lastDay, places, playing + 1, waiting);
    }

    Attendance withOneMoreWaiting() {
        return new Attendance(coming, lastDay, places, playing, waiting + 1);
    }

    boolean hasRoomFor(long newcomers) {
        return !coming || newcomers == 0 || places == null || playing + newcomers <= places;
    }

    boolean letsTheNextOneIn() {
        return hasRoomFor(1) && (!coming || waiting == 0 || lastDay);
    }

    boolean letsAGuestIn() {
        return hasRoomFor(1) && waiting == 0;
    }

    long movingUp() {
        if (!coming || lastDay) {
            return 0;
        }
        return places == null ? waiting : Math.clamp(places - playing, 0L, waiting);
    }
}
