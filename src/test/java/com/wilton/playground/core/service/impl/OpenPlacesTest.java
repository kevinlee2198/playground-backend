package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.repository.AbstractDataJpaTest;
import com.wilton.playground.common.security.queryplan.SqlFragment;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class OpenPlacesTest extends AbstractDataJpaTest {

    private static final Instant NOW = Instant.parse("2026-04-19T18:00:00Z");
    private static final Duration A_DAY = Duration.ofDays(1);
    private static final Duration A_SECOND = Duration.ofSeconds(1);

    @Autowired
    private GameRepository gameRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void aGameIsOpenUntilADayAfterItsPlan_orAfterItsLaterRealStart_whileItIsPlannedOrPlayed_inJavaAsInSql() {
        Instant justOver = NOW.minus(A_DAY);
        Instant justOpen = justOver.plus(A_SECOND);
        Instant longAgo = NOW.minus(A_DAY.multipliedBy(5));
        Map<Long, Boolean> open = new HashMap<>();
        for (GameStatus status : GameStatus.values()) {
            boolean notEnded =
                    Set.of(GameStatus.SCHEDULED, GameStatus.IN_PROGRESS).contains(status);
            open.put(game(status, NOW.plus(A_DAY), null), notEnded);
            open.put(game(status, justOpen, null), notEnded);
            open.put(game(status, justOver, null), false);
            open.put(game(status, longAgo, justOpen), notEnded);
            open.put(game(status, longAgo, justOver), false);
            open.put(started(justOpen, game(status, longAgo, null)), notEnded);
            open.put(started(justOver, game(status, longAgo, null)), false);
            open.put(started(justOpen, game(status, longAgo, justOver)), notEnded);
            open.put(started(longAgo, game(status, longAgo, justOpen)), notEnded);
            open.put(started(longAgo, game(status, longAgo, justOver)), false);
        }
        Set<Long> expected = open.entrySet().stream()
                .filter(Map.Entry::getValue)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());

        assertThat(openInJava(open.keySet())).isEqualTo(expected);
        assertThat(openAsGames(open.keySet())).isEqualTo(expected);
        assertThat(openInSql(open.keySet())).isEqualTo(expected);
    }

    private Set<Long> openInJava(Set<Long> gameIds) {
        return gameRepository.findPlaceRowsByIdIn(gameIds).stream()
                .filter(game -> OpenPlaces.isOpen(game, NOW))
                .map(game -> game.getId())
                .collect(Collectors.toSet());
    }

    private Set<Long> openAsGames(Set<Long> gameIds) {
        return gameRepository.findAllById(gameIds).stream()
                .filter(game -> OpenPlaces.isOpen(game, NOW))
                .map(Game::getId)
                .collect(Collectors.toSet());
    }

    private Set<Long> openInSql(Set<Long> gameIds) {
        SqlFragment open = OpenPlaces.isOpen(NOW);
        Query query = entityManager
                .createNativeQuery("SELECT g.id FROM game g WHERE g.id IN (:gameIds) AND " + open.sql(), Long.class)
                .setParameter("gameIds", gameIds);
        open.parameters().forEach(query::setParameter);
        List<?> ids = query.getResultList();
        return ids.stream().map(Long.class::cast).collect(Collectors.toSet());
    }

    private Long started(Instant moment, Long gameId) {
        Game game = gameRepository.findById(gameId).orElseThrow();
        game.setStartedAt(moment);
        return gameRepository.saveAndFlush(game).getId();
    }

    private Long game(GameStatus status, Instant start, Instant end) {
        Game game = new Game();
        game.setSportType(SportType.BASKETBALL);
        game.setGameStatus(status);
        game.setStartDate(start);
        game.setEndDate(end);
        game.setTimeZone("UTC");
        return gameRepository.saveAndFlush(game).getId();
    }
}
