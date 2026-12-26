package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.Game;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What one request has loaded about its games, for its later questions about them. A game whose revision went up in
 * between, as in a request with two mutations, is loaded again.
 */
class FactsByGame<T> {

    private record GameVersion(Long gameId, long revision) {
        static GameVersion of(Game game) {
            return new GameVersion(game.getId(), game.getRevision());
        }
    }

    private final Map<GameVersion, T> loaded = new HashMap<>();

    synchronized Map<Long, T> of(Collection<Game> games, Function<List<Game>, Map<Long, T>> load) {
        List<Game> missing = games.stream()
                .filter(game -> !loaded.containsKey(GameVersion.of(game)))
                .toList();
        if (!missing.isEmpty()) {
            Map<Long, T> facts = load.apply(missing);
            missing.forEach(game -> loaded.put(GameVersion.of(game), facts.get(game.getId())));
        }
        return games.stream().collect(Collectors.toMap(Game::getId, game -> loaded.get(GameVersion.of(game))));
    }
}
