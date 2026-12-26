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

    private record Loaded<T>(long revision, T facts) {}

    private final Map<Long, Loaded<T>> loadedByGameId = new HashMap<>();

    synchronized Map<Long, T> of(Collection<Game> games, Function<List<Game>, Map<Long, T>> load) {
        List<Game> missing = games.stream().filter(game -> !isLoaded(game)).toList();
        if (!missing.isEmpty()) {
            Map<Long, T> facts = load.apply(missing);
            missing.forEach(game ->
                    loadedByGameId.put(game.getId(), new Loaded<>(game.getRevision(), facts.get(game.getId()))));
        }
        return games.stream()
                .collect(Collectors.toMap(
                        Game::getId, game -> loadedByGameId.get(game.getId()).facts()));
    }

    private boolean isLoaded(Game game) {
        Loaded<T> loaded = loadedByGameId.get(game.getId());
        return loaded != null && loaded.revision() == game.getRevision();
    }
}
