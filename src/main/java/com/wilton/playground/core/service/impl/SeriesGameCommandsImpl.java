package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.SeriesGameCommands;
import com.wilton.playground.user.domain.Person;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class SeriesGameCommandsImpl implements SeriesGameCommands {

    private final GameRepository gameRepository;
    private final GameWriteGate gameWriteGate;
    private final GameAnswers gameAnswers;
    private final StandingInvitations standingInvitations;
    private final GameEventPublisher gameEventPublisher;
    private final Clock clock;

    @Autowired
    SeriesGameCommandsImpl(
            GameRepository gameRepository,
            GameWriteGate gameWriteGate,
            GameAnswers gameAnswers,
            StandingInvitations standingInvitations,
            GameEventPublisher gameEventPublisher) {
        this(gameRepository, gameWriteGate, gameAnswers, standingInvitations, gameEventPublisher, Clock.systemUTC());
    }

    SeriesGameCommandsImpl(
            GameRepository gameRepository,
            GameWriteGate gameWriteGate,
            GameAnswers gameAnswers,
            StandingInvitations standingInvitations,
            GameEventPublisher gameEventPublisher,
            Clock clock) {
        this.gameRepository = gameRepository;
        this.gameWriteGate = gameWriteGate;
        this.gameAnswers = gameAnswers;
        this.standingInvitations = standingInvitations;
        this.gameEventPublisher = gameEventPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void putRegularIn(Long seriesId, Person regular) {
        List<Long> ids = gameRepository.findComingIdsBySourceSeriesId(seriesId, clock.instant());
        for (LockedGame locked : gameWriteGate.lockForWrite(ids)) {
            Long gameId = locked.game().getId();
            if (gameAnswers.putRegularsIn(locked.game(), List.of(regular))) {
                standingInvitations.accept(gameId, regular.getUserId());
                gameEventPublisher.pushGameChanged(gameId);
            }
        }
    }
}
