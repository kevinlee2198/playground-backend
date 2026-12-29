package com.wilton.playground.core.service;

import com.wilton.playground.core.repository.GameSideRepository;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameParticipantUserIdResolver {

    private final GameSideRepository gameSideRepository;

    @Autowired
    public GameParticipantUserIdResolver(GameSideRepository gameSideRepository) {
        this.gameSideRepository = gameSideRepository;
    }

    @Transactional(readOnly = true)
    public Set<Long> resolveParticipantUserIds(Long gameId) {
        return gameSideRepository.findUserIdsByGameId(gameId);
    }
}
