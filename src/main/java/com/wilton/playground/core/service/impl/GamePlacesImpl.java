package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.repository.GamePlaceRow;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GamePlaces;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
class GamePlacesImpl implements GamePlaces {

    private final GameRepository gameRepository;

    @Autowired
    GamePlacesImpl(GameRepository gameRepository) {
        this.gameRepository = gameRepository;
    }

    @Override
    public Map<Long, Place> placesOf(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return Map.of();
        }
        return gameRepository.findPlaceRowsByIdIn(gameIds).stream()
                .filter(row -> row.getPlace() != null)
                .collect(Collectors.toMap(GamePlaceRow::getId, GamePlaceRow::getPlace));
    }
}
