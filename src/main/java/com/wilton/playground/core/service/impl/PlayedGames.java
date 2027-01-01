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
import java.util.function.Predicate;
import java.util.stream.Collectors;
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

    Set<Long> playedAmong(Collection<Game> games) {
        Instant now = Instant.now();
        Set<Long> played = idsWhere(games, game -> ComingGames.hasBegun(game, now));
        played.addAll(withNumbersAmong(idsWhere(games, game -> game.getGameStatus() == GameStatus.CANCELLED)));
        played.addAll(among(idsWhere(games, game -> ComingGames.isComing(game, now))));
        return played;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findPersonsWhoPlayedWith(Collection<Long> personIds, Long userId) {
        if (personIds.isEmpty()) {
            return Set.of();
        }
        List<GameAthlete> shared = gameAthleteRepository.findInGamesWithAnotherRowOf(userId, personIds);
        Set<Long> played = playedAmong(shared.stream().map(GameAthlete::getGame).toList());
        return shared.stream()
                .filter(place -> played.contains(place.getGame().getId()))
                .map(place -> place.getPerson().getId())
                .collect(Collectors.toSet());
    }

    private static Set<Long> idsWhere(Collection<Game> games, Predicate<Game> condition) {
        return games.stream().filter(condition).map(Game::getId).collect(Collectors.toCollection(HashSet::new));
    }
}
