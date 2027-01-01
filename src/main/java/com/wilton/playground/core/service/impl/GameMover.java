package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.ComingGames;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.dto.SeriesGameValues;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.stereotype.Component;

@Component
class GameMover {

    private final PlaceTimeZones placeTimeZones;
    private final GameAnswers gameAnswers;
    private final GameReminderMarks gameReminderMarks;
    private final PlayedGames playedGames;
    private final LineUps lineUps;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    GameMover(
            PlaceTimeZones placeTimeZones,
            GameAnswers gameAnswers,
            GameReminderMarks gameReminderMarks,
            PlayedGames playedGames,
            LineUps lineUps,
            ApplicationEventPublisher applicationEventPublisher) {
        this.placeTimeZones = placeTimeZones;
        this.gameAnswers = gameAnswers;
        this.gameReminderMarks = gameReminderMarks;
        this.playedGames = playedGames;
        this.lineUps = lineUps;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    record Movement(boolean isAChange, boolean isNews, Instant previousStart) {}

    Movement move(
            LockedGame locked,
            Long actorId,
            ArgumentValue<Place> newPlace,
            ArgumentValue<String> newCourt,
            ArgumentValue<LocalDateTime> newLocalStart) {
        Game game = locked.game();
        Instant oldStart = game.getStartDate();
        boolean wasComing = gameAnswers.isComing(game);
        Movement movement = change(game, actorId, gameAnswers::isComing, () -> {
            callIfNotOmitted(
                    newPlace,
                    place -> changePlace(
                            game, place, placeTimeZones.zoneOf(place).orElse(game.getTimeZone())));
            callIfNotOmitted(newCourt, court -> game.setPlace(Place.atCourt(game.getPlace(), court)));
            callIfNotOmittedRejectNull(
                    newLocalStart,
                    localStart -> changeStart(game, TimeZones.momentOf(localStart, game.getTimeZone())),
                    "localStart");
        });
        if (isPutOff(oldStart, game.getStartDate())) {
            putOff(locked, oldStart, wasComing);
        }
        if (movement.isNews()) {
            applicationEventPublisher.publishEvent(new GameMovedEvent(game.getId(), actorId, movement.previousStart()));
        }
        return movement;
    }

    private static boolean isPutOff(Instant oldStart, Instant newStart) {
        return newStart.isAfter(oldStart) && newStart.isAfter(Instant.now());
    }

    private void putOff(LockedGame locked, Instant oldStart, boolean wasComing) {
        requireNothingRecorded(Set.of(locked.game().getId()));
        catchUpIfComingAgain(locked, oldStart, wasComing);
    }

    private void requireNothingRecorded(Set<Long> gameIds) {
        if (!playedGames.among(gameIds).isEmpty()) {
            throw new WrongStateException();
        }
    }

    private void catchUpIfComingAgain(LockedGame locked, Instant oldStart, boolean wasComing) {
        Game game = locked.game();
        if (!wasComing && gameAnswers.isComing(game) && game.getLeagueId() != null) {
            lineUps.catchUp(locked, oldStart);
        }
    }

    void requireNotPlayed(List<LockedGame> locked) {
        if (locked.stream().map(LockedGame::game).anyMatch(GameMover::wasStarted)) {
            throw new WrongStateException();
        }
        requireNothingRecorded(locked.stream().map(game -> game.game().getId()).collect(Collectors.toSet()));
    }

    private static boolean wasStarted(Game game) {
        return game.getGameStatus() != GameStatus.SCHEDULED && game.getGameStatus() != GameStatus.CANCELLED;
    }

    void moveToDay(LockedGame locked, Long actorId, LocalDate day) {
        Game game = locked.game();
        Instant oldStart = game.getStartDate();
        boolean wasComing = gameAnswers.isComing(game);
        LocalTime clockTime =
                TimeZones.clockTimeOf(oldStart, game.getTimeZone()).toLocalTime();
        change(
                game,
                actorId,
                gameAnswers::isComing,
                () -> changeStart(game, TimeZones.momentOf(day.atTime(clockTime), game.getTimeZone())));
        if (!gameAnswers.isComing(game)) {
            throw new InputNotAcceptedException();
        }
        catchUpIfComingAgain(locked, oldStart, wasComing);
    }

    Movement moveWithSeries(
            Game game, SeriesGameValues before, SeriesGameValues after, String newTimeZone, Long actorId, Instant now) {
        boolean placeChanges = !Objects.equals(before.place(), after.place());
        boolean onlyTheCourtChanges = placeChanges && areEqualExceptForTheCourt(before.place(), after.place());
        boolean isAtTheSeriesPlace = onlyTheCourtChanges
                ? Objects.equals(game.getPlace(), before.place())
                : areEqualExceptForTheCourt(game.getPlace(), before.place());
        boolean isAtTheSeriesTime = before.hasStartOf(game);
        boolean placeFollows = placeChanges && isAtTheSeriesPlace;
        boolean timeZoneFollows = newTimeZone != null && isAtTheSeriesPlace && (placeChanges || isAtTheSeriesTime);

        Instant oldStart = game.getStartDate();
        Instant oldEnd = game.getEndDate();
        String timeZone = timeZoneFollows ? newTimeZone : game.getTimeZone();
        Instant start = oldStart;
        if (isAtTheSeriesTime) {
            start = after.startOn(game.getSourceOccurrenceDate(), timeZone);
        } else if (timeZoneFollows) {
            start = TimeZones.momentOf(TimeZones.clockTimeOf(oldStart, game.getTimeZone()), timeZone);
        }
        if (!start.isAfter(now)) {
            start = oldStart;
            timeZone = placeFollows ? timeZone : game.getTimeZone();
        }
        Instant end = oldEnd;
        if (oldEnd != null) {
            end = start.plus(before.hasDurationOf(game) ? after.duration() : Duration.between(oldStart, oldEnd));
        }
        Place place = placeFollows ? after.place() : game.getPlace();
        return moveTo(game, actorId, now, place, timeZone, start, end);
    }

    private static boolean areEqualExceptForTheCourt(Place one, Place other) {
        return Objects.equals(Place.atCourt(one, null), Place.atCourt(other, null));
    }

    private Movement moveTo(
            Game game, Long actorId, Instant now, Place place, String timeZone, Instant start, Instant end) {
        return change(game, actorId, moved -> ComingGames.isComing(moved, now), () -> {
            game.setPlace(place);
            game.setTimeZone(timeZone);
            game.setStartDate(start);
            game.setEndDate(end);
        });
    }

    private Movement change(Game game, Long actorId, Predicate<Game> isComing, Runnable change) {
        Values before = Values.of(game);
        boolean wasComing = isComing.test(game);
        change.run();
        Values after = Values.of(game);
        boolean isAChange = !after.equals(before);
        if (!isAChange || game.getGameStatus() != GameStatus.SCHEDULED) {
            return new Movement(isAChange, false, null);
        }
        boolean clockTimeChanged = !after.localStart().equals(before.localStart());
        boolean dayChanged =
                !after.localStart().toLocalDate().equals(before.localStart().toLocalDate());
        boolean placeChanged = !Objects.equals(after.place(), before.place());
        if (isComing.test(game)) {
            if (dayChanged) {
                gameAnswers.askAgain(game, actorId);
            }
            if (clockTimeChanged) {
                gameReminderMarks.gameMoved(game, dayChanged);
            }
        } else if (clockTimeChanged || wasComing) {
            throw new InputNotAcceptedException();
        }
        return new Movement(true, clockTimeChanged || placeChanged, clockTimeChanged ? before.start() : null);
    }

    private record Values(Place place, String timeZone, Instant start, Instant end) {

        static Values of(Game game) {
            return new Values(game.getPlace(), game.getTimeZone(), game.getStartDate(), game.getEndDate());
        }

        LocalDateTime localStart() {
            return TimeZones.clockTimeOf(start, timeZone);
        }
    }

    private static void changePlace(Game game, Place place, String timeZone) {
        String before = game.getTimeZone();
        game.setPlace(place);
        game.setTimeZone(timeZone);
        if (game.getGameStatus() == GameStatus.SCHEDULED && !timeZone.equals(before)) {
            changeStart(game, TimeZones.momentOf(TimeZones.clockTimeOf(game.getStartDate(), before), timeZone));
        }
    }

    private static void changeStart(Game game, Instant start) {
        if (game.getGameStatus() == GameStatus.COMPLETE && isPutOff(game.getStartDate(), start)) {
            throw new WrongStateException();
        }
        Instant end = game.getEndDate();
        if (end != null && game.getGameStatus() == GameStatus.SCHEDULED) {
            game.setEndDate(start.plus(Duration.between(game.getStartDate(), end)));
        } else if (end != null && start.isAfter(end)) {
            throw new InputNotAcceptedException();
        }
        game.setStartDate(start);
    }
}
