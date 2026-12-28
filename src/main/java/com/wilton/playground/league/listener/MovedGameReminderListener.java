package com.wilton.playground.league.listener;

import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import com.wilton.playground.league.casual.service.OccurrenceNotificationService;
import com.wilton.playground.league.competition.service.LeagueGameReminderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
class MovedGameReminderListener {

    private final LeagueGameReminderService leagueGameReminderService;
    private final OccurrenceNotificationService occurrenceNotificationService;

    @Autowired
    MovedGameReminderListener(
            LeagueGameReminderService leagueGameReminderService,
            OccurrenceNotificationService occurrenceNotificationService) {
        this.leagueGameReminderService = leagueGameReminderService;
        this.occurrenceNotificationService = occurrenceNotificationService;
    }

    @EventListener
    public void on(GameMovedEvent event) {
        if (event.toAnotherDay()) {
            leagueGameReminderService.forgetReminder(event.gameId());
            occurrenceNotificationService.forgetReminder(event.gameId());
        }
    }
}
