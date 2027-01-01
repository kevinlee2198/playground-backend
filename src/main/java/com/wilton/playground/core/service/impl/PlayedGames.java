package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameStatsPresence;
import com.wilton.playground.core.service.GamesTogether;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class PlayedGames implements GamesTogether {

    private final GameRepository gameRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameStatsPresence gameStatsPresence;

    @Autowired
    PlayedGames(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            GameStatsPresence gameStatsPresence) {
        this.gameRepository = gameRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameStatsPresence = gameStatsPresence;
    }

    Set<Long> among(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> played = new HashSet<>(gameRepository.findIdsWithAResultOrAScoreAmong(gameIds));
        played.addAll(withNumbersAmong(gameIds));
        return played;
    }

    Set<Long> withNumbersAmong(Collection<Long> gameIds) {
        return gameStatsPresence.findGamesWithNumbersAmong(gameIds);
    }

    Set<Long> notPlayedAmong(Collection<Game> games) {
        Instant now = Instant.now();
        Set<Long> cancelled = idsOf(games.stream().filter(game -> game.getGameStatus() == GameStatus.CANCELLED));
        Set<Long> coming = idsOf(games.stream().filter(game -> ComingGames.isComing(game, now)));
        cancelled.removeAll(withNumbersAmong(List.copyOf(cancelled)));
        coming.removeAll(among(List.copyOf(coming)));
        cancelled.addAll(coming);
        return cancelled;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findPersonsWhoPlayedWith(Collection<Long> personIds, Long userId) {
        if (personIds.isEmpty()) {
            return Set.of();
        }
        List<GameAthlete> shared = gameAthleteRepository.findInGamesWithAnotherRowOf(userId, personIds);
        Set<Long> notPlayed =
                notPlayedAmong(shared.stream().map(GameAthlete::getGame).collect(Collectors.toSet()));
        return shared.stream()
                .filter(place -> !notPlayed.contains(place.getGame().getId()))
                .map(place -> place.getPerson().getId())
                .collect(Collectors.toSet());
    }

    private static Set<Long> idsOf(Stream<Game> games) {
        return games.map(Game::getId).collect(Collectors.toCollection(HashSet::new));
    }
}
