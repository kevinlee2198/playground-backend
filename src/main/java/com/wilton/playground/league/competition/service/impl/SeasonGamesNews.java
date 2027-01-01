package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.PeopleOfGames;
import com.wilton.playground.core.service.dto.GamesMoved;
import com.wilton.playground.league.competition.event.GamesChange;
import com.wilton.playground.league.competition.event.SeasonGamesChangedEvent;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

@Component
class SeasonGamesNews {

    private static final int MAX_GAMES_IN_A_MESSAGE = 20;

    private final PeopleOfGames peopleOfGames;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    SeasonGamesNews(PeopleOfGames peopleOfGames, ApplicationEventPublisher eventPublisher) {
        this.peopleOfGames = peopleOfGames;
        this.eventPublisher = eventPublisher;
    }

    void published(Long seasonId, List<Long> gameIds, Long actorId) {
        tell(seasonId, GamesChange.PUBLISHED, exceptWhoSaidNo(gameIds), actorId, null, null);
    }

    void willBeTakenBack(Long seasonId, List<Long> gameIds, Long actorId) {
        Map<Long, List<Long>> withoutGames = new HashMap<>();
        exceptWhoSaidNo(gameIds).keySet().forEach(userId -> withoutGames.put(userId, List.of()));
        tell(seasonId, GamesChange.TAKEN_BACK, withoutGames, actorId, null, null);
    }

    void cancelled(Long seasonId, List<Game> games, Long actorId) {
        if (games.isEmpty()) {
            return;
        }
        List<Long> gameIds = games.stream().map(Game::getId).toList();
        String reason = games.getFirst().getCancelNote();
        tell(seasonId, GamesChange.CANCELLED, exceptWhoSaidNo(gameIds), actorId, reason, null);
    }

    void moved(Long seasonId, GamesMoved moved, LocalDate day, Long actorId) {
        tell(seasonId, GamesChange.MOVED, alsoWhoSaidNo(moved.toAnotherDay()), actorId, null, day);
        tell(seasonId, GamesChange.RESUMED, exceptWhoSaidNo(moved.onAgain()), actorId, null, day);
    }

    private Map<Long, List<Long>> exceptWhoSaidNo(Collection<Long> gameIds) {
        return theirGames(gameIds, Set.of());
    }

    private Map<Long, List<Long>> alsoWhoSaidNo(Set<Long> gameIds) {
        return theirGames(gameIds, gameIds);
    }

    private Map<Long, List<Long>> theirGames(Collection<Long> gameIds, Set<Long> gameIdsWithAnotherStart) {
        return gameIds.isEmpty() ? Map.of() : peopleOfGames.gameIdsByAccount(gameIds, gameIdsWithAnotherStart);
    }

    private void tell(
            Long seasonId,
            GamesChange change,
            Map<Long, List<Long>> gameIdsByUserId,
            Long actorId,
            String reason,
            LocalDate toDate) {
        Map<Long, List<Long>> others = new HashMap<>();
        gameIdsByUserId.forEach((userId, gameIds) -> others.put(
                userId, gameIds.stream().limit(MAX_GAMES_IN_A_MESSAGE).toList()));
        others.remove(actorId);
        if (!others.isEmpty()) {
            eventPublisher.publishEvent(new SeasonGamesChangedEvent(seasonId, change, others, actorId, reason, toDate));
        }
    }
}
