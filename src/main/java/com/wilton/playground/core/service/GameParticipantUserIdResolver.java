package com.wilton.playground.core.service;

import com.wilton.playground.core.repository.GamePlayerRepository;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameParticipantUserIdResolver {

    private final GamePlayerRepository gamePlayerRepository;

    @Autowired
    public GameParticipantUserIdResolver(GamePlayerRepository gamePlayerRepository) {
        this.gamePlayerRepository = gamePlayerRepository;
    }

    @Transactional(readOnly = true)
    public Set<Long> resolveParticipantUserIds(Long gameId) {
        return gamePlayerRepository.findUserIdsByGameId(gameId);
    }
}
