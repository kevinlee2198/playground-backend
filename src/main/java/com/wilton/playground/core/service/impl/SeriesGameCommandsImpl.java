package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameInvitationStatus;
import com.wilton.playground.core.repository.GameAthleteRepository;
import com.wilton.playground.core.repository.GameInvitationRepository;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameMetadataService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.SeriesGameCommands;
import com.wilton.playground.core.service.dto.SeriesGameValues;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.sport.GameMetadataRequest;
import com.wilton.playground.user.domain.Person;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class SeriesGameCommandsImpl implements SeriesGameCommands {

    private final GameRepository gameRepository;
    private final GameAthleteRepository gameAthleteRepository;
    private final GameInvitationRepository gameInvitationRepository;
    private final GameWriteGate gameWriteGate;
    private final GameCommands gameCommands;
    private final GameMover gameMover;
    private final GameMetadataService gameMetadataService;
    private final GameAnswers gameAnswers;
    private final StandingInvitations standingInvitations;
    private final GameEventPublisher gameEventPublisher;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final Clock clock;

    @Autowired
    SeriesGameCommandsImpl(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            GameInvitationRepository gameInvitationRepository,
            GameWriteGate gameWriteGate,
            GameCommands gameCommands,
            GameMover gameMover,
            GameMetadataService gameMetadataService,
            GameAnswers gameAnswers,
            StandingInvitations standingInvitations,
            GameEventPublisher gameEventPublisher,
            ApplicationEventPublisher applicationEventPublisher) {
        this(
                gameRepository,
                gameAthleteRepository,
                gameInvitationRepository,
                gameWriteGate,
                gameCommands,
                gameMover,
                gameMetadataService,
                gameAnswers,
                standingInvitations,
                gameEventPublisher,
                applicationEventPublisher,
                Clock.systemUTC());
    }

    SeriesGameCommandsImpl(
            GameRepository gameRepository,
            GameAthleteRepository gameAthleteRepository,
            GameInvitationRepository gameInvitationRepository,
            GameWriteGate gameWriteGate,
            GameCommands gameCommands,
            GameMover gameMover,
            GameMetadataService gameMetadataService,
            GameAnswers gameAnswers,
            StandingInvitations standingInvitations,
            GameEventPublisher gameEventPublisher,
            ApplicationEventPublisher applicationEventPublisher,
            Clock clock) {
        this.gameRepository = gameRepository;
        this.gameAthleteRepository = gameAthleteRepository;
        this.gameInvitationRepository = gameInvitationRepository;
        this.gameWriteGate = gameWriteGate;
        this.gameCommands = gameCommands;
        this.gameMover = gameMover;
        this.gameMetadataService = gameMetadataService;
        this.gameAnswers = gameAnswers;
        this.standingInvitations = standingInvitations;
        this.gameEventPublisher = gameEventPublisher;
        this.applicationEventPublisher = applicationEventPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void putRegularIn(Long seriesId, Person regular) {
        List<Long> ids = gameRepository.findComingIdsBySourceSeriesId(seriesId, clock.instant());
        for (LockedGame locked : gameWriteGate.lockForWrite(ids)) {
            Long gameId = locked.game().getId();
            if (gameAnswers.putRegularsIn(locked.game(), List.of(regular))) {
                standingInvitations.accept(gameId, regular.getUserId());
                gameEventPublisher.pushGameChanged(gameId);
            }
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void change(Long seriesId, SeriesGameValues before, SeriesGameValues after, String timeZone, Long actorId) {
        if (before.equals(after) && timeZone == null) {
            return;
        }
        Instant now = clock.instant();
        List<Long> ids = gameRepository.findComingOrCancelledIdsBySourceSeriesId(seriesId, now);
        for (LockedGame locked : gameWriteGate.lockForWrite(ids)) {
            Game game = locked.game();
            if (!ComingGames.isComingOrCancelled(game, now)) {
                continue;
            }
            boolean moved = move(game, before, after, timeZone, actorId, now);
            boolean placesChanged = changePlaces(game, before, after);
            boolean settingsChanged = changeSettings(locked, before.settings(), after.settings());
            if (moved || placesChanged || settingsChanged) {
                gameRepository.save(game);
                gameAnswers.settleAfterAChange(locked);
                gameEventPublisher.pushGameChanged(game.getId());
            }
        }
    }

    private boolean move(
            Game game, SeriesGameValues before, SeriesGameValues after, String newTimeZone, Long actorId, Instant now) {
        boolean placeStays = Objects.equals(before.place(), after.place());
        boolean onlyTheCourtChanges = !placeStays && areEqualExceptForTheCourt(before.place(), after.place());
        boolean isAtTheSeriesPlace = onlyTheCourtChanges
                ? Objects.equals(game.getPlace(), before.place())
                : areEqualExceptForTheCourt(game.getPlace(), before.place());
        boolean isAtTheSeriesTime = startsAtTheTimeOf(before, game);
        boolean placeFollows = !placeStays && isAtTheSeriesPlace;
        boolean timeZoneFollows =
                newTimeZone != null && isAtTheSeriesPlace && (placeFollows || placeStays && isAtTheSeriesTime);

        Instant oldStart = game.getStartDate();
        String timeZone = timeZoneFollows ? newTimeZone : game.getTimeZone();
        Instant start = oldStart;
        if (isAtTheSeriesTime) {
            start = startOn(game.getSourceOccurrenceDate(), after, timeZone);
        } else if (timeZoneFollows) {
            LocalDateTime clockTime = TimeZones.clockTimeOf(oldStart, game.getTimeZone());
            start = TimeZones.momentOf(clockTime, timeZone);
        }
        if (!start.isAfter(now)) {
            start = oldStart;
            timeZone = placeFollows ? timeZone : game.getTimeZone();
        }
        Duration oldDuration = durationOf(game);
        Duration duration = before.duration().equals(oldDuration) ? after.duration() : oldDuration;
        Instant end = duration == null ? null : start.plus(duration);
        Place place = placeFollows ? after.place() : game.getPlace();

        boolean changes = !start.equals(oldStart)
                || !timeZone.equals(game.getTimeZone())
                || !Objects.equals(end, game.getEndDate())
                || !Objects.equals(place, game.getPlace());
        if (changes) {
            gameMover.moveTo(game, actorId, place, timeZone, start, end);
        }
        return changes;
    }

    private static boolean changePlaces(Game game, SeriesGameValues before, SeriesGameValues after) {
        if (Objects.equals(before.places(), after.places()) || !Objects.equals(game.getPlaces(), before.places())) {
            return false;
        }
        game.setPlaces(after.places());
        return true;
    }

    private boolean changeSettings(LockedGame locked, GameMetadataRequest before, GameMetadataRequest after) {
        if (before.equals(after)) {
            return false;
        }
        Game game = locked.game();
        boolean formatFollows = before.format() != after.format()
                && settingsOf(game).format() == before.format()
                && gameAnswers.canPlayAnotherFormat(locked);
        return gameMetadataService.changeWithSeries(game, before, after, formatFollows);
    }

    private GameMetadataRequest settingsOf(Game game) {
        return GameMetadataRequest.of(gameMetadataService.getGameMetadata(game));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void end(Long seriesId, LocalDate lastDay, Long actorId) {
        Instant now = clock.instant();
        List<LockedGame> later =
                gameWriteGate.lockForWrite(gameRepository.findComingIdsBySourceSeriesId(seriesId, now)).stream()
                        .filter(locked -> ComingGames.isComing(locked.game(), now)
                                && locked.game().getSourceOccurrenceDate().isAfter(lastDay))
                        .toList();
        if (later.isEmpty()) {
            return;
        }
        Set<Long> withSomebody = gamesWithSomebody(
                later.stream().map(locked -> locked.game().getId()).toList());
        List<LockedGame> empty = new ArrayList<>();
        for (LockedGame locked : later) {
            if (withSomebody.contains(locked.game().getId())) {
                cancel(locked.game(), actorId);
            } else {
                empty.add(locked);
            }
        }
        gameCommands.deleteGames(empty);
    }

    private Set<Long> gamesWithSomebody(List<Long> gameIds) {
        Set<Long> result = new HashSet<>();
        gameAthleteRepository.findByGame_IdInOrderByIdAsc(gameIds).stream()
                .filter(athlete -> athlete.isPlays() || athlete.getAnswer() == GameAnswer.WAITING)
                .forEach(athlete -> result.add(athlete.getGame().getId()));
        gameInvitationRepository
                .findByGame_IdInAndStatusIn(
                        gameIds, List.of(GameInvitationStatus.PENDING, GameInvitationStatus.ACCEPTED))
                .forEach(invitation -> result.add(invitation.getGame().getId()));
        return result;
    }

    private void cancel(Game game, Long actorId) {
        game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.CANCEL));
        gameRepository.save(game);
        applicationEventPublisher.publishEvent(new GameCancelledEvent(game.getId(), actorId, null));
        gameEventPublisher.pushGameChanged(game.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> findChangedByHand(Collection<Long> gameIds, Map<Long, SeriesGameValues> valuesBySeriesId) {
        Instant now = clock.instant();
        Set<Long> changed = new HashSet<>();
        gameRepository.findAllById(gameIds).stream()
                .filter(game -> ComingGames.isComingOrCancelled(game, now)
                        && valuesBySeriesId.containsKey(game.getSourceSeriesId()))
                .collect(Collectors.groupingBy(Game::getSportType))
                .forEach((sportType, games) -> {
                    List<Long> ids = games.stream().map(Game::getId).toList();
                    Map<Long, GameMetadataRequest> settings =
                            gameMetadataService.getGameMetadata(ids, sportType, Scrollable.ofSize(ids.size())).stream()
                                    .collect(Collectors.toMap(
                                            metadata -> metadata.getId(),
                                            metadata -> GameMetadataRequest.of(metadata)));
                    games.stream()
                            .filter(game -> !hasTheValuesOf(
                                    valuesBySeriesId.get(game.getSourceSeriesId()), game, settings.get(game.getId())))
                            .forEach(game -> changed.add(game.getId()));
                });
        return changed;
    }

    private static boolean hasTheValuesOf(SeriesGameValues series, Game game, GameMetadataRequest settings) {
        return startsAtTheTimeOf(series, game)
                && series.duration().equals(durationOf(game))
                && Objects.equals(series.places(), game.getPlaces())
                && Objects.equals(series.place(), game.getPlace())
                && series.settings().equals(settings);
    }

    private static boolean startsAtTheTimeOf(SeriesGameValues series, Game game) {
        return game.getStartDate().equals(startOn(game.getSourceOccurrenceDate(), series, game.getTimeZone()));
    }

    private static Instant startOn(LocalDate date, SeriesGameValues series, String timeZone) {
        return TimeZones.momentOf(date.atTime(series.startTime()), timeZone);
    }

    private static Duration durationOf(Game game) {
        return game.getEndDate() == null ? null : Duration.between(game.getStartDate(), game.getEndDate());
    }

    private static boolean areEqualExceptForTheCourt(Place one, Place other) {
        return Objects.equals(Place.atCourt(one, null), Place.atCourt(other, null));
    }
}
