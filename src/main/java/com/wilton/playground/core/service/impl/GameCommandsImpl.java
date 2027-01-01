package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GamesMoved;
import com.wilton.playground.core.service.dto.GamesToSchedule;
import com.wilton.playground.core.service.dto.event.GameResumedEvent;
import com.wilton.playground.core.service.impl.GameMover.Movement;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.FileRemoval;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameCommandsImpl implements GameCommands {

    private static final Logger log = LoggerFactory.getLogger(GameCommandsImpl.class);

    private final GameCreation gameCreation;
    private final GameScheduling gameScheduling;
    private final GameRepository gameRepository;
    private final GameSideRepository gameSideRepository;
    private final GameMediaRepository gameMediaRepository;
    private final LineUps lineUps;
    private final GameEventPublisher gameEventPublisher;
    private final GameAnswers gameAnswers;
    private final GameMover gameMover;
    private final GameReminderMarks gameReminderMarks;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final FileRemoval fileRemoval;

    @Autowired
    GameCommandsImpl(
            GameCreation gameCreation,
            GameScheduling gameScheduling,
            GameRepository gameRepository,
            GameSideRepository gameSideRepository,
            GameMediaRepository gameMediaRepository,
            LineUps lineUps,
            GameEventPublisher gameEventPublisher,
            GameAnswers gameAnswers,
            GameMover gameMover,
            GameReminderMarks gameReminderMarks,
            ApplicationEventPublisher applicationEventPublisher,
            FileRemoval fileRemoval) {
        this.gameCreation = gameCreation;
        this.gameScheduling = gameScheduling;
        this.gameRepository = gameRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameMediaRepository = gameMediaRepository;
        this.lineUps = lineUps;
        this.gameEventPublisher = gameEventPublisher;
        this.gameAnswers = gameAnswers;
        this.gameMover = gameMover;
        this.gameReminderMarks = gameReminderMarks;
        this.applicationEventPublisher = applicationEventPublisher;
        this.fileRemoval = fileRemoval;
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
    public List<Long> scheduleGames(GamesToSchedule schedule) {
        return gameScheduling.schedule(schedule);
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
            cancel(game, null);
            ids.add(game.getId());
        }
        log.info("Cancelling {} game(s) for an owner archive; this commits or rolls back with it", ids.size());
        return ids;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void put(LockedGame locked, GameSide side, Collection<Person> persons) {
        lineUps.put(locked, side, persons);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void joined(Long leagueTeamId, Person person) {
        lineUps.joined(leagueTeamId, person);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void left(Long leagueTeamId, Person person, Set<Long> stillOnLeagueTeamIds) {
        lineUps.left(leagueTeamId, person, stillOnLeagueTeamIds);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void leftLeague(Long leagueId, Person person) {
        lineUps.leftLeague(leagueId, person);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void sameAccount(Person from, Person to) {
        lineUps.sameAccount(from, to);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void personLooksDifferent(Person person) {
        gameRepository.findIdsByPersonId(person.getId()).forEach(gameEventPublisher::pushGameChanged);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void teamLooksDifferent(Long leagueTeamId) {
        gameSideRepository.findGameIdsByLeagueTeamId(leagueTeamId).forEach(gameEventPublisher::pushGameChanged);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Game resume(LockedGame locked, Long actorId) {
        Game game = locked.game();
        game.resume();
        if (!gameAnswers.isComing(game)) {
            throw new WrongStateException();
        }
        applicationEventPublisher.publishEvent(new GameResumedEvent(game.getId(), actorId));
        return saveResumed(locked);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Game resumeAndMove(LockedGame locked, Long actorId, LocalDateTime localStart) {
        Game game = locked.game();
        game.resume();
        Movement movement = gameMover.move(
                locked,
                actorId,
                ArgumentValue.omitted(),
                ArgumentValue.omitted(),
                ArgumentValue.ofNullable(localStart));
        if (!gameAnswers.isComing(game)) {
            throw new InputNotAcceptedException();
        }
        if (!movement.isNews()) {
            applicationEventPublisher.publishEvent(new GameResumedEvent(game.getId(), actorId));
        }
        return saveResumed(locked);
    }

    private Game saveResumed(LockedGame locked) {
        Game saved = saveComing(locked);
        log.info("Game {} is on after all", saved.getId());
        return saved;
    }

    private Game saveComing(LockedGame locked) {
        Game saved = gameRepository.save(locked.game());
        gameAnswers.settleAfterAChange(locked, false);
        gameReminderMarks.everybodyWasTold(saved);
        gameEventPublisher.pushGameChanged(saved.getId());
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Game> cancel(List<LockedGame> locked, String reason) {
        List<Game> notYetCancelled = locked.stream()
                .map(LockedGame::game)
                .filter(game -> game.getGameStatus() != GameStatus.CANCELLED)
                .toList();
        notYetCancelled.forEach(game -> cancel(game, reason));
        return notYetCancelled;
    }

    private void cancel(Game game, String reason) {
        game.cancel(reason);
        gameRepository.save(game);
        gameEventPublisher.pushGameChanged(game.getId());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public GamesMoved moveToDay(List<LockedGame> lockedGames, Long actorId, LocalDate day) {
        List<LockedGame> cancelled = lockedGames.stream()
                .filter(locked -> locked.game().getGameStatus() == GameStatus.CANCELLED)
                .toList();
        cancelled.forEach(locked -> locked.game().resume());
        gameMover.requireNotPlayed(lockedGames);
        Set<Long> toAnotherDay = new HashSet<>();
        Set<Long> onAgain = new HashSet<>();
        for (LockedGame locked : lockedGames) {
            Long gameId = locked.game().getId();
            if (gameMover.moveToDay(locked, actorId, day).isAChange()) {
                toAnotherDay.add(gameId);
                saveComing(locked);
            } else if (cancelled.contains(locked)) {
                onAgain.add(gameId);
                saveComing(locked);
            }
        }
        return new GamesMoved(toAnotherDay, onAgain);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<LockedGame> lockOpenToTheRoster(Collection<Long> gameIds) {
        return lineUps.lockOpenToTheRoster(gameIds, Instant.now());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteGames(List<LockedGame> locked) {
        if (locked.isEmpty()) {
            return;
        }
        List<Long> ids = locked.stream().map(game -> game.game().getId()).toList();
        gameSideRepository.findWithLockByGame_IdInOrderByIdAsc(ids);
        gameMediaRepository.findWithLockByGame_IdInOrderByIdAsc(ids);
        gameRepository.deleteAllByIdInBatch(ids);
        fileRemoval.removeAllOf(UploadPurpose.GAME_MEDIA, ids);
    }
}
