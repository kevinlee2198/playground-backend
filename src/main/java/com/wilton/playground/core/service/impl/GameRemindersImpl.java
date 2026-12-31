package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameReminderKind;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameReminderSentRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameReminders;
import com.wilton.playground.core.service.dto.event.GameReminderDueEvent;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameRemindersImpl implements GameReminders {

    private final GameRepository gameRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameReminderSentRepository gameReminderSentRepository;
    private final GameReminderMarks gameReminderMarks;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    GameRemindersImpl(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            GameReminderSentRepository gameReminderSentRepository,
            GameReminderMarks gameReminderMarks,
            ApplicationEventPublisher applicationEventPublisher) {
        this.gameRepository = gameRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameReminderSentRepository = gameReminderSentRepository;
        this.gameReminderMarks = gameReminderMarks;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> findDueGameIds(Instant now) {
        return gameReminderSentRepository.findDueGameIds(
                now,
                GameReminderKind.QUESTION.latestStartDueAt(now),
                GameReminderKind.DAY_BEFORE.latestStartDueAt(now));
    }

    @Override
    @Transactional
    public boolean askAndRemind(Long gameId, Instant now) {
        List<Game> locked = gameRepository.findWithShareLockByIdInOrderByIdAsc(List.of(gameId));
        if (locked.isEmpty()) {
            return false;
        }
        Game game = locked.getFirst();
        boolean asks = hasAPlaceFree(game, now) && sendIfDue(game, GameReminderKind.QUESTION, now);
        boolean reminds = sendIfDue(game, GameReminderKind.DAY_BEFORE, now);
        return asks || reminds;
    }

    private boolean hasAPlaceFree(Game game, Instant now) {
        long playing = gameAthleteRepository.countByGame_IdAndPlaysTrue(game.getId());
        return Attendance.of(game, now, playing, 0).hasRoomFor(1);
    }

    private boolean sendIfDue(Game game, GameReminderKind kind, Instant now) {
        if (!gameReminderMarks.claimIfDue(game, kind, now)) {
            return false;
        }
        applicationEventPublisher.publishEvent(new GameReminderDueEvent(game.getId(), kind));
        return true;
    }
}
