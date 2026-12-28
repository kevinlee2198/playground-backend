package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameMovedToAnotherDayHook;
import com.wilton.playground.league.competition.repository.GameReminderSentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class LeagueGameReminderAgainHook implements GameMovedToAnotherDayHook {

    private final GameReminderSentRepository sentRepository;

    @Autowired
    LeagueGameReminderAgainHook(GameReminderSentRepository sentRepository) {
        this.sentRepository = sentRepository;
    }

    @Override
    public void afterMoveToAnotherDay(Game game) {
        if (game.getLeagueId() != null) {
            sentRepository.deleteById(game.getId());
        }
    }
}
