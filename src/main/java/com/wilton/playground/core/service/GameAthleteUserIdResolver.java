package com.wilton.playground.core.service;

import com.wilton.playground.core.repository.GameAthleteRepository;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameAthleteUserIdResolver {

    private final GameAthleteRepository gameAthleteRepository;

    @Autowired
    public GameAthleteUserIdResolver(GameAthleteRepository gameAthleteRepository) {
        this.gameAthleteRepository = gameAthleteRepository;
    }

    /** The accounts that play. */
    @Transactional(readOnly = true)
    public Set<Long> resolveAthleteUserIds(Long gameId) {
        return gameAthleteRepository.findUserIdsByGameId(gameId);
    }

    @Transactional(readOnly = true)
    public Set<Long> resolvePlaceUserIds(Long gameId) {
        return gameAthleteRepository.findPlaceUserIdsByGameId(gameId);
    }
}
