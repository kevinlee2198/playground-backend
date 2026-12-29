package com.wilton.playground.league.listener;

import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.league.competition.service.LeagueGameReminderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
class MovedGameReminderListener {

    private final LeagueGameReminderService leagueGameReminderService;

    @Autowired
    MovedGameReminderListener(LeagueGameReminderService leagueGameReminderService) {
        this.leagueGameReminderService = leagueGameReminderService;
    }

    @EventListener
    public void on(GameMovedEvent event) {
        if (event.toAnotherDay()) {
            leagueGameReminderService.forgetReminder(event.gameId());
        }
    }
}
