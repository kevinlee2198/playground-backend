package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmitted;
import static com.wilton.playground.common.util.ArgumentValueUtil.callIfNotOmittedRejectNull;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.service.geo.PlaceTimeZones;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.service.GameMovedToAnotherDayHook;
import com.wilton.playground.core.service.LockedGame;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.graphql.data.ArgumentValue;
import org.springframework.stereotype.Component;

@Component
class GameMover {

    private final PlaceTimeZones placeTimeZones;
    private final List<GameMovedToAnotherDayHook> movedToAnotherDayHooks;

    @Autowired
    GameMover(PlaceTimeZones placeTimeZones, List<GameMovedToAnotherDayHook> movedToAnotherDayHooks) {
        this.placeTimeZones = placeTimeZones;
        this.movedToAnotherDayHooks = movedToAnotherDayHooks;
    }

    void move(
            LockedGame locked,
            ArgumentValue<Place> newPlace,
            ArgumentValue<String> newCourt,
            ArgumentValue<LocalDateTime> newLocalStart) {
        Game game = locked.game();
        LocalDate dayBefore = dayAtThePlace(game);
        callIfNotOmitted(newPlace, place -> changePlace(game, place));
        callIfNotOmitted(newCourt, court -> changeCourt(game, court));
        callIfNotOmittedRejectNull(
                newLocalStart,
                localStart -> changeStart(game, TimeZones.momentOf(localStart, game.getTimeZone())),
                "localStart");
        if (game.getGameStatus() == GameStatus.SCHEDULED && !dayAtThePlace(game).equals(dayBefore)) {
            movedToAnotherDayHooks.forEach(hook -> hook.afterMoveToAnotherDay(game));
        }
    }

    private static LocalDate dayAtThePlace(Game game) {
        return TimeZones.clockTimeOf(game.getStartDate(), game.getTimeZone()).toLocalDate();
    }

    private void changePlace(Game game, Place place) {
        String before = game.getTimeZone();
        String after = placeTimeZones.zoneOf(place == null ? null : place.geo()).orElse(before);
        game.setPlace(place);
        game.setTimeZone(after);
        if (game.getGameStatus() == GameStatus.SCHEDULED && !after.equals(before)) {
            changeStart(game, TimeZones.momentOf(TimeZones.clockTimeOf(game.getStartDate(), before), after));
        }
    }

    private static void changeCourt(Game game, String court) {
        if (game.getPlace() != null) {
            game.setPlace(game.getPlace().withCourt(court));
        } else if (court != null) {
            throw new WrongStateException();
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
