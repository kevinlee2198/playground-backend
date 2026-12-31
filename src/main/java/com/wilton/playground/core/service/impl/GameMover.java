package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.PlaceTimeZones;
import com.wilton.playground.core.service.dto.SeriesGameValues;
import com.wilton.playground.core.service.dto.event.GameMovedEvent;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.stereotype.Component;

@Component
class GameMover {

    private final PlaceTimeZones placeTimeZones;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Autowired
    GameMover(PlaceTimeZones placeTimeZones, ApplicationEventPublisher applicationEventPublisher) {
        this.placeTimeZones = placeTimeZones;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    void move(
            LockedGame locked,
            Long actorId,
            ArgumentValue<Place> newPlace,
            ArgumentValue<String> newCourt,
            ArgumentValue<LocalDateTime> newLocalStart) {
        Game game = locked.game();
        moveAndAnnounce(game, actorId, () -> {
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
    }

    boolean moveWithSeries(
            Game game, SeriesGameValues before, SeriesGameValues after, String newTimeZone, Long actorId, Instant now) {
        boolean placeStays = Objects.equals(before.place(), after.place());
        boolean onlyTheCourtChanges = !placeStays && areEqualExceptForTheCourt(before.place(), after.place());
        boolean isAtTheSeriesPlace = onlyTheCourtChanges
                ? Objects.equals(game.getPlace(), before.place())
                : areEqualExceptForTheCourt(game.getPlace(), before.place());
        Instant oldStart = game.getStartDate();
        boolean isAtTheSeriesTime = oldStart.equals(before.startOn(game.getSourceOccurrenceDate(), game.getTimeZone()));
        boolean placeFollows = !placeStays && isAtTheSeriesPlace;
        boolean timeZoneFollows =
                newTimeZone != null && isAtTheSeriesPlace && (placeFollows || placeStays && isAtTheSeriesTime);

        String timeZone = timeZoneFollows ? newTimeZone : game.getTimeZone();
        Instant start = oldStart;
        if (isAtTheSeriesTime) {
            start = after.startOn(game.getSourceOccurrenceDate(), timeZone);
        } else if (timeZoneFollows) {
            start = TimeZones.momentOf(localStartOf(game), timeZone);
        }
        if (!start.isAfter(now)) {
            start = oldStart;
            timeZone = placeFollows ? timeZone : game.getTimeZone();
        }
        Duration oldDuration = game.getEndDate() == null ? null : Duration.between(oldStart, game.getEndDate());
        Duration duration = before.duration().equals(oldDuration) ? after.duration() : oldDuration;
        Instant end = duration == null ? null : start.plus(duration);
        Place place = placeFollows ? after.place() : game.getPlace();

        if (start.equals(oldStart)
                && timeZone.equals(game.getTimeZone())
                && Objects.equals(end, game.getEndDate())
                && Objects.equals(place, game.getPlace())) {
            return false;
        }
        moveTo(game, actorId, place, timeZone, start, end);
        return true;
    }

    private static boolean areEqualExceptForTheCourt(Place one, Place other) {
        return Objects.equals(Place.atCourt(one, null), Place.atCourt(other, null));
    }

    private void moveTo(Game game, Long actorId, Place place, String timeZone, Instant start, Instant end) {
        moveAndAnnounce(game, actorId, () -> {
            game.setPlace(place);
            game.setTimeZone(timeZone);
            game.setStartDate(start);
            game.setEndDate(end);
        });
    }

    private void moveAndAnnounce(Game game, Long actorId, Runnable move) {
        Place placeBefore = game.getPlace();
        Instant startBefore = game.getStartDate();
        LocalDateTime localStartBefore = localStartOf(game);
        move.run();
        LocalDateTime localStart = localStartOf(game);
        boolean clockTimeChanged = !localStart.equals(localStartBefore);
        boolean placeChanged = !Objects.equals(game.getPlace(), placeBefore);
        if (game.getGameStatus() == GameStatus.SCHEDULED && (clockTimeChanged || placeChanged)) {
            boolean dayChanged = !localStart.toLocalDate().equals(localStartBefore.toLocalDate());
            applicationEventPublisher.publishEvent(
                    new GameMovedEvent(game.getId(), actorId, clockTimeChanged ? startBefore : null, dayChanged));
        }
    }

    private static LocalDateTime localStartOf(Game game) {
        return TimeZones.clockTimeOf(game.getStartDate(), game.getTimeZone());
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
        Instant end = game.getEndDate();
        if (end != null && game.getGameStatus() == GameStatus.SCHEDULED) {
            game.setEndDate(start.plus(Duration.between(game.getStartDate(), end)));
        } else if (end != null && start.isAfter(end)) {
            throw new InputNotAcceptedException();
        }
        game.setStartDate(start);
    }
}
