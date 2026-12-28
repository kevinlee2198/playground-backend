package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameCommandsImpl implements GameCommands {

    private static final Logger log = LoggerFactory.getLogger(GameCommandsImpl.class);

    private final GameRepository gameRepository;
    private final GameEventPublisher gameEventPublisher;
    private final GameWriteGate gameWriteGate;
    private final GameMover gameMover;
    private final Clock clock;

    @Autowired
    GameCommandsImpl(
            GameRepository gameRepository,
            GameEventPublisher gameEventPublisher,
            GameWriteGate gameWriteGate,
            GameMover gameMover) {
        this(gameRepository, gameEventPublisher, gameWriteGate, gameMover, Clock.systemUTC());
    }

    GameCommandsImpl(
            GameRepository gameRepository,
            GameEventPublisher gameEventPublisher,
            GameWriteGate gameWriteGate,
            GameMover gameMover,
            Clock clock) {
        this.gameRepository = gameRepository;
        this.gameEventPublisher = gameEventPublisher;
        this.gameWriteGate = gameWriteGate;
        this.gameMover = gameMover;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt) {
        if (gameIds.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (Game game : gameRepository.findWithLockByIdInOrderByIdAsc(gameIds)) {
            if (!isScheduledAfter(archivedAt, game)) {
                continue;
            }
            game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.CANCEL));
            gameRepository.save(game);
            gameEventPublisher.pushGameChanged(game.getId());
            ids.add(game.getId());
        }
        log.info("Cancelling {} game(s) for an owner archive; this commits or rolls back with it", ids.size());
        return ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void moveWithSeries(Long seriesId, Place before, Place after, String timeZone, Long actorId) {
        if (Objects.equals(before, after)) {
            return;
        }
        boolean onlyTheCourtChanges = areEqualExceptForTheCourt(before, after);
        Instant now = clock.instant();
        List<Long> ids = gameRepository.findIdsBySourceSeriesIdAndGameStatusAndStartDateAfter(
                seriesId, GameStatus.SCHEDULED, now);
        for (LockedGame locked : gameWriteGate.lockForWrite(ids)) {
            Game game = locked.game();
            boolean isWhereTheSeriesWas = onlyTheCourtChanges
                    ? Objects.equals(game.getPlace(), before)
                    : areEqualExceptForTheCourt(game.getPlace(), before);
            if (isScheduledAfter(now, game) && isWhereTheSeriesWas) {
                gameMover.moveTo(locked, actorId, after, timeZone == null ? game.getTimeZone() : timeZone);
                gameRepository.save(game);
                gameEventPublisher.pushGameChanged(game.getId());
            }
        }
    }

    private static boolean isScheduledAfter(Instant moment, Game game) {
        return game.getGameStatus() == GameStatus.SCHEDULED
                && game.getStartDate().isAfter(moment);
    }

    private static boolean areEqualExceptForTheCourt(Place one, Place other) {
        return Objects.equals(Place.atCourt(one, null), Place.atCourt(other, null));
    }
}
