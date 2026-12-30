package com.wilton.playground.core.service;

import com.wilton.playground.core.repository.GameAthleteRepository;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameParticipantUserIdResolver {

    private final GameAthleteRepository gameAthleteRepository;

    @Autowired
    public GameParticipantUserIdResolver(GameAthleteRepository gameAthleteRepository) {
        this.gameAthleteRepository = gameAthleteRepository;
    }

    @Transactional(readOnly = true)
    public Set<Long> resolveParticipantUserIds(Long gameId) {
        return gameAthleteRepository.findUserIdsByGameId(gameId);
    }
}
