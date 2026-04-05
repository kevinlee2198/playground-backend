package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.repository.GameInvitationRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameInviteeResolver {

    private final GameInvitationRepository gameInvitationRepository;

    public record GameInvitees(List<String> pendingInviteeIds, List<String> acceptedInviteeIds) {}

    @Autowired
    public GameInviteeResolver(GameInvitationRepository gameInvitationRepository) {
        this.gameInvitationRepository = gameInvitationRepository;
    }

    @Transactional(readOnly = true)
    public GameInvitees resolve(Long gameId) {
        List<String> pending =
                gameInvitationRepository.findInviteeIdsByGameIdAndStatus(gameId, GameInvitationStatus.PENDING);
        List<String> accepted =
                gameInvitationRepository.findInviteeIdsByGameIdAndStatus(gameId, GameInvitationStatus.ACCEPTED);
        return new GameInvitees(pending, accepted);
    }
}
