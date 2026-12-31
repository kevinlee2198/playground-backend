package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameStatsPresence;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.FileRemoval;
import com.wilton.playground.user.domain.Person;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameCommandsImpl implements GameCommands {

    private static final Logger log = LoggerFactory.getLogger(GameCommandsImpl.class);

    private final GameCreation gameCreation;
    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final GameInvitationRepository gameInvitationRepository;
    private final GameMediaRepository gameMediaRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameAthleteAdder gameAthleteAdder;
    private final GameEventPublisher gameEventPublisher;
    private final GameWriteGate gameWriteGate;
    private final GameMover gameMover;
    private final GameStatsPresence gameStatsPresence;
    private final GameAnswers gameAnswers;
    private final FileRemoval fileRemoval;
    private final Clock clock;

    @Autowired
    GameCommandsImpl(
            GameCreation gameCreation,
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameInvitationRepository gameInvitationRepository,
            GameMediaRepository gameMediaRepository,
            GameAthleteRepository gameAthleteRepository,
            GameAthleteAdder gameAthleteAdder,
            GameEventPublisher gameEventPublisher,
            GameWriteGate gameWriteGate,
            GameMover gameMover,
            GameStatsPresence gameStatsPresence,
            GameAnswers gameAnswers,
            FileRemoval fileRemoval) {
        this(
                gameCreation,
                gameRepository,
                gameSideRepository,
                gameInvitationRepository,
                gameMediaRepository,
                gameAthleteRepository,
                gameAthleteAdder,
                gameEventPublisher,
                gameWriteGate,
                gameMover,
                gameStatsPresence,
                gameAnswers,
                fileRemoval,
                Clock.systemUTC());
    }

    GameCommandsImpl(
            GameCreation gameCreation,
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameInvitationRepository gameInvitationRepository,
            GameMediaRepository gameMediaRepository,
            GameAthleteRepository gameAthleteRepository,
            GameAthleteAdder gameAthleteAdder,
            GameEventPublisher gameEventPublisher,
            GameWriteGate gameWriteGate,
            GameMover gameMover,
            GameStatsPresence gameStatsPresence,
            GameAnswers gameAnswers,
            FileRemoval fileRemoval,
            Clock clock) {
        this.gameCreation = gameCreation;
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameInvitationRepository = gameInvitationRepository;
        this.gameMediaRepository = gameMediaRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameAthleteAdder = gameAthleteAdder;
        this.gameEventPublisher = gameEventPublisher;
        this.gameWriteGate = gameWriteGate;
        this.gameMover = gameMover;
        this.gameStatsPresence = gameStatsPresence;
        this.gameAnswers = gameAnswers;
        this.fileRemoval = fileRemoval;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Game createWithoutAnOwner(CreateGameRequest request, List<Person> regulars) {
        Game game = gameCreation.create(request, null);
        gameAnswers.putRegularsIn(game, regulars);
        return game;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt) {
        if (gameIds.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (Game game : gameRepository.findWithLockByIdInOrderByIdAsc(gameIds)) {
            if (!ComingGames.isComing(game, archivedAt)) {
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
        List<Long> ids = gameRepository.findComingIdsBySourceSeriesId(seriesId, now);
        for (LockedGame locked : gameWriteGate.lockForWrite(ids)) {
            Game game = locked.game();
            boolean isWhereTheSeriesWas = onlyTheCourtChanges
                    ? Objects.equals(game.getPlace(), before)
                    : areEqualExceptForTheCourt(game.getPlace(), before);
            if (ComingGames.isComing(game, now) && isWhereTheSeriesWas) {
                gameMover.moveTo(locked, actorId, after, timeZone == null ? game.getTimeZone() : timeZone);
                gameRepository.save(game);
                gameAnswers.settleAfterAChange(locked);
                gameEventPublisher.pushGameChanged(game.getId());
            }
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSide refreshSide(LockedGame locked, Long sideId, String name, String color, Set<Long> userIds) {
        Long gameId = locked.game().getId();
        if (gameStatsPresence.hasNumbers(gameId)) {
            throw new WrongStateException();
        }
        GameSide side = gameSideRepository.findWithLockById(sideId).orElseThrow();
        Set<Long> joining = new HashSet<>(userIds);
        Set<Long> leaving = new HashSet<>();
        boolean placed = false;
        for (GameAthlete athlete : gameAthleteRepository.findByGame_IdOrderByIdAsc(gameId)) {
            Long userId = athlete.getPerson().getUserId();
            if (userId == null) {
                continue;
            }
            joining.remove(userId);
            if (athlete.getSide() == null && userIds.contains(userId)) {
                athlete.moveTo(side);
                placed = true;
            } else if (athlete.isOn(sideId) && !userIds.contains(userId)) {
                leaving.add(userId);
            }
        }
        boolean differs = placed
                || !leaving.isEmpty()
                || !joining.isEmpty()
                || !Objects.equals(side.getName(), name)
                || !Objects.equals(side.getColor(), color);
        side.setName(name);
        side.setColor(color);
        if (!leaving.isEmpty()) {
            gameAthleteRepository.deleteBySideIdAndUserIdIn(sideId, leaving);
        }
        gameAthleteAdder.addAccounts(side, joining);

        if (differs) {
            gameEventPublisher.pushGameChanged(gameId);
        }
        return side;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteGames(List<LockedGame> locked) {
        if (locked.isEmpty()) {
            return;
        }
        List<Long> ids = locked.stream().map(game -> game.game().getId()).toList();
        gameSideRepository.findWithLockByGame_IdInOrderByIdAsc(ids);
        gameInvitationRepository.findWithLockByGame_IdInOrderByIdAsc(ids);
        gameMediaRepository.findWithLockByGame_IdInOrderByIdAsc(ids);
        gameRepository.deleteAllByIdInBatch(ids);
        fileRemoval.removeAllOf(UploadPurpose.GAME_MEDIA, ids);
    }

    private static boolean areEqualExceptForTheCourt(Place one, Place other) {
        return Objects.equals(Place.atCourt(one, null), Place.atCourt(other, null));
    }
}
