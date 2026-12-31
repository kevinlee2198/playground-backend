package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.GameInvitation;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.repository.GameInvitationRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class StandingInvitations {

    private static final Set<GameInvitationStatus> STANDING =
            Set.of(GameInvitationStatus.PENDING, GameInvitationStatus.ACCEPTED);

    private final GameInvitationRepository gameInvitationRepository;

    @Autowired
    StandingInvitations(GameInvitationRepository gameInvitationRepository) {
        this.gameInvitationRepository = gameInvitationRepository;
    }

    boolean accept(Long gameId, Long userId) {
        Optional<GameInvitation> invitation = lock(gameId, userId);
        invitation
                .filter(standing -> standing.getStatus() == GameInvitationStatus.PENDING)
                .ifPresent(pending -> {
                    pending.setStatus(GameInvitationStatus.ACCEPTED);
                    pending.setAcceptedDate(Instant.now());
                });
        return invitation.isPresent();
    }

    Long deleteAndGetInviterId(Long gameId, Long userId) {
        Optional<GameInvitation> invitation = lock(gameId, userId);
        invitation.ifPresent(gameInvitationRepository::delete);
        return invitation.map(deleted -> deleted.getInviter().getId()).orElse(null);
    }

    Map<Long, Set<Long>> inviteeIdsByGameId(Collection<Long> gameIds) {
        return gameInvitationRepository.findByGame_IdInAndStatusIn(gameIds, STANDING).stream()
                .collect(Collectors.groupingBy(
                        invitation -> invitation.getGame().getId(),
                        Collectors.mapping(invitation -> invitation.getInvitee().getId(), Collectors.toSet())));
    }

    private Optional<GameInvitation> lock(Long gameId, Long userId) {
        return gameInvitationRepository.findWithLockByGame_IdAndInvitee_IdAndStatusIn(gameId, userId, STANDING);
    }
}
