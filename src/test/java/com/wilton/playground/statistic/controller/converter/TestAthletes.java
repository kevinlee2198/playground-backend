package com.wilton.playground.statistic.controller.converter;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.user.domain.Person;

final class TestAthletes {

    private TestAthletes() {}

    static GameAthlete athlete(Long userId, Long gameId) {
        Game game = new Game();
        game.setId(gameId);
        GameSide side = new GameSide();
        side.setGame(game);
        return new GameAthlete(side, Person.ofAccount(userId));
    }
}
