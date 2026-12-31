package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameReminderKind;
import com.wilton.playground.core.repository.GameReminderSentRepository;
import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameReminderMarks {

    private final GameReminderSentRepository gameReminderSentRepository;
    private final Clock clock;

    @Autowired
    GameReminderMarks(GameReminderSentRepository gameReminderSentRepository) {
        this(gameReminderSentRepository, Clock.systemUTC());
    }

    GameReminderMarks(GameReminderSentRepository gameReminderSentRepository, Clock clock) {
        this.gameReminderSentRepository = gameReminderSentRepository;
        this.clock = clock;
    }

    boolean claim(Game game, GameReminderKind kind) {
        return gameReminderSentRepository.claim(game.getId(), kind.name()) == 1;
    }

    void gameMade(Game game) {
        markIfPassed(game, GameReminderKind.DAY_BEFORE);
    }

    void gameMoved(Game game, boolean toAnotherDay) {
        if (toAnotherDay) {
            gameReminderSentRepository.deleteByGameId(game.getId());
        }
        everybodyWasAsked(game);
    }

    void everybodyWasAsked(Game game) {
        for (GameReminderKind kind : GameReminderKind.values()) {
            markIfPassed(game, kind);
        }
    }

    private void markIfPassed(Game game, GameReminderKind kind) {
        Instant now = clock.instant();
        if (ComingGames.isComing(game, now) && kind.isDueFor(game.getStartDate(), now)) {
            claim(game, kind);
        }
    }
}
