package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.service.geo.PlaceTimeZones;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.LockedGame;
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
                            game,
                            place,
                            placeTimeZones
                                    .zoneOf(place == null ? null : place.geo())
                                    .orElse(game.getTimeZone())));
            callIfNotOmitted(newCourt, court -> game.setPlace(Place.atCourt(game.getPlace(), court)));
            callIfNotOmittedRejectNull(
                    newLocalStart,
                    localStart -> changeStart(game, TimeZones.momentOf(localStart, game.getTimeZone())),
                    "localStart");
        });
    }

    void moveTo(LockedGame locked, Long actorId, Place place, String timeZone) {
        moveAndAnnounce(locked.game(), actorId, () -> changePlace(locked.game(), place, timeZone));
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
