package com.wilton.playground.league.casual.service.impl;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameMovedToAnotherDayHook;
import com.wilton.playground.league.casual.domain.OccurrenceNotificationSentId;
import com.wilton.playground.league.casual.repository.OccurrenceNotificationSentRepository;
import com.wilton.playground.notification.domain.NotificationTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class OccurrenceReminderAgainHook implements GameMovedToAnotherDayHook {

    private final OccurrenceNotificationSentRepository sentRepository;

    @Autowired
    OccurrenceReminderAgainHook(OccurrenceNotificationSentRepository sentRepository) {
        this.sentRepository = sentRepository;
    }

    @Override
    public void afterMoveToAnotherDay(Game game) {
        if (game.getSourceSeriesId() != null) {
            sentRepository.deleteById(new OccurrenceNotificationSentId(
                    game.getSourceSeriesId(),
                    game.getSourceOccurrenceDate(),
                    NotificationTemplate.GAME_SERIES_OCCURRENCE_REMINDER));
        }
    }
}
