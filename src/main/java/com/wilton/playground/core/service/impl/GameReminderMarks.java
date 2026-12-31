package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameReminderKind;
import com.wilton.playground.core.repository.GameReminderSentRepository;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameReminderMarks {

    private final GameReminderSentRepository gameReminderSentRepository;

    @Autowired
    GameReminderMarks(GameReminderSentRepository gameReminderSentRepository) {
        this.gameReminderSentRepository = gameReminderSentRepository;
    }

    boolean claimIfDue(Game game, GameReminderKind kind, Instant now) {
        return ComingGames.isComing(game, now)
                && kind.isDueFor(game.getStartDate(), now)
                && gameReminderSentRepository.claim(game.getId(), kind.name()) == 1;
    }

    void gameMade(Game game) {
        claimIfDue(game, GameReminderKind.DAY_BEFORE, Instant.now());
    }

    void gameMoved(Game game, boolean toAnotherDay) {
        if (toAnotherDay) {
            gameReminderSentRepository.deleteByGameId(game.getId());
        }
        everybodyWasTold(game);
    }

    void everybodyWasTold(Game game) {
        Instant now = Instant.now();
        for (GameReminderKind kind : GameReminderKind.values()) {
            claimIfDue(game, kind, now);
        }
    }
}
