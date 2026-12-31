package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameDepartures;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameDeparturesImpl implements GameDepartures {

    private final GameRepository gameRepository;
    private final GameWriteGate gameWriteGate;
    private final GameAnswers gameAnswers;
    private final StandingInvitations standingInvitations;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    GameDeparturesImpl(
            GameRepository gameRepository,
            GameWriteGate gameWriteGate,
            GameAnswers gameAnswers,
            StandingInvitations standingInvitations,
            GameEventPublisher gameEventPublisher) {
        this.gameRepository = gameRepository;
        this.gameWriteGate = gameWriteGate;
        this.gameAnswers = gameAnswers;
        this.standingInvitations = standingInvitations;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveGamesOfGroup(Long groupId, Long userId) {
        Instant now = Instant.now();
        leave(gameRepository.findComingOrCancelledIdsOfPersonByGroupId(groupId, userId, now), userId, now);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leaveAllGames(Long userId) {
        Instant now = Instant.now();
        leave(gameRepository.findComingOrCancelledIdsOfPerson(userId, now), userId, now);
    }

    private void leave(List<Long> gameIds, Long userId, Instant now) {
        for (LockedGame locked : gameWriteGate.lockForWrite(gameIds)) {
            if (!ComingGames.isComingOrCancelled(locked.game(), now)) {
                continue;
            }
            Long gameId = locked.game().getId();
            boolean placeGone = gameAnswers.removeAccount(locked, userId);
            boolean invitationGone = standingInvitations.delete(gameId, userId);
            if (placeGone || invitationGone) {
                gameEventPublisher.pushGameChanged(gameId);
            }
        }
    }
}
