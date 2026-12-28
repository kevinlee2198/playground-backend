package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.league.competition.repository.GameReminderSentRepository;
import com.wilton.playground.league.competition.service.LeagueGameReminderService;
import com.wilton.playground.league.shared.service.NotificationRecipients;
import com.wilton.playground.league.shared.service.ReminderWindows;
import com.wilton.playground.notification.domain.NotificationTemplate;
import com.wilton.playground.notification.service.NotificationPublisher;
import com.wilton.playground.notification.service.dto.CreateNotificationRequest;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class LeagueGameReminderServiceImpl implements LeagueGameReminderService {

    private static final Logger log = LoggerFactory.getLogger(LeagueGameReminderServiceImpl.class);

    private final GameRepository gameRepository;
    private final GameWriteGate gameWriteGate;
    private final GameReminderSentRepository sentRepository;
    private final NotificationRecipients recipients;
    private final NotificationPublisher notificationPublisher;

    @Autowired
    LeagueGameReminderServiceImpl(
            GameRepository gameRepository,
            GameWriteGate gameWriteGate,
            GameReminderSentRepository sentRepository,
            NotificationRecipients recipients,
            NotificationPublisher notificationPublisher) {
        this.gameRepository = gameRepository;
        this.gameWriteGate = gameWriteGate;
        this.sentRepository = sentRepository;
        this.recipients = recipients;
        this.notificationPublisher = notificationPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> findDueGameIds(Instant now) {
        return gameRepository
                .findByLeagueIdIsNotNullAndGameStatusAndStartDateGreaterThanAndStartDateLessThanEqual(
                        GameStatus.SCHEDULED, now, now.plus(ReminderWindows.REMINDER_LEAD))
                .stream()
                .map(Game::getId)
                .toList();
    }

    @Override
    @Transactional
    public boolean remind(Long gameId, Instant now) {
        Game game = gameWriteGate.lockForWrite(gameId).map(LockedGame::game).orElse(null);
        if (game == null
                || game.getLeagueId() == null
                || game.getGameStatus() != GameStatus.SCHEDULED
                || !ReminderWindows.inReminderWindow(game.getStartDate(), now)) {
            return false;
        }
        if (sentRepository.claim(gameId) == 0) {
            return false;
        }
        Set<Long> recipientIds = recipients.gameRosters(gameId);
        log.debug("Pre-game reminder for league game {}: {} recipient(s)", gameId, recipientIds.size());
        if (!recipientIds.isEmpty()) {
            notificationPublisher.publish(CreateNotificationRequest.forRecipients(
                    UUID.randomUUID(), NotificationTemplate.GAME_REMINDER, recipientIds, Map.of("gameId", gameId)));
        }
        return true;
    }

    @Override
    @Transactional
    public void forgetReminder(Long gameId) {
        sentRepository.deleteById(gameId);
    }
}
