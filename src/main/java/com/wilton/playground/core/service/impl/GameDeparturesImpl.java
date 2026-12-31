package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameDepartures;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import java.time.Instant;
import java.util.List;
import java.util.Set;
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

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void takeTypedNameOffGamesOfGroup(Long groupId, Long personId, Long actorUserId) {
        Instant now = Instant.now();
        List<Long> gameIds = gameRepository.findComingOrCancelledIdsOfTypedNameByGroupId(groupId, personId, now);
        gameAnswers
                .removeTypedName(lockedAhead(gameIds, now), personId, actorUserId)
                .forEach(gameEventPublisher::pushGameChanged);
    }

    private List<LockedGame> lockedAhead(List<Long> gameIds, Instant now) {
        return gameWriteGate.lockForWrite(gameIds).stream()
                .filter(locked -> ComingGames.isComingOrCancelled(locked.game(), now))
                .toList();
    }

    private void leave(List<Long> gameIds, Long userId, Instant now) {
        List<LockedGame> ahead = lockedAhead(gameIds, now);
        Set<Long> withoutTheirPlace = gameAnswers.removeAccount(ahead, userId);
        for (LockedGame locked : ahead) {
            Long gameId = locked.game().getId();
            boolean invitationGone = standingInvitations.deleteAndGetInviterId(gameId, userId) != null;
            if (withoutTheirPlace.contains(gameId) || invitationGone) {
                gameEventPublisher.pushGameChanged(gameId);
            }
        }
    }
}
