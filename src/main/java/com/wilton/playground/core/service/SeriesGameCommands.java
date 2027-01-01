package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.dto.SeriesGameValues;
import com.wilton.playground.core.service.dto.event.GamesChangedEvent;
import com.wilton.playground.user.domain.Person;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

/**
 * What a change of a group's series does to its games. A command asks no permission: the caller has asked. It runs only
 * inside the caller's transaction, which holds the lock on the series' group and then the lock on the series, and has
 * loaded none of the games. It locks the games in ascending id order and tells their open pages. The people of the games
 * it moves or cancels hear of all of them at once, through one {@link GamesChangedEvent}.
 */
public interface SeriesGameCommands {

    /** Puts an account's own person in the coming games they have not answered, or has them wait where no place is free. */
    void putRegularIn(Long seriesId, Person regular);

    /**
     * Gives the series' games that start later than now, the cancelled ones too, each value that changes, unless the
     * game's own differs from the series' old one because somebody changed it there. A game on another court of the old
     * place moves along to a new place. A game that has teams keeps its format, and a game whose new start has passed
     * already keeps its start. The people in a game stay in it; who waited gets a place that is new.
     *
     * @param timeZone the series' new time zone, or null if it stays the same. A game keeps its clock time in it. If the
     *     place stays, only the games at the series' place and time get it.
     */
    void change(Long seriesId, SeriesGameValues before, SeriesGameValues after, String timeZone, Long actorId);

    /**
     * Cancels the series' coming games of the dates after this day where somebody plays, waits or is invited, and
     * deletes the others.
     *
     * @param newSeriesId the series that takes over from this one, of which its people are told too, or null
     */
    void end(Long seriesId, LocalDate lastDay, Long newSeriesId, Long actorId);

    /**
     * Which of these games, of those that start later than now, differ from their series in a value. Of a cancelled game
     * the place does not count, because not everybody may see it. A read, for which no lock is needed.
     */
    Set<Long> findChangedByHand(
            Collection<Long> gameIds, Map<Long, SeriesGameValues> valuesBySeriesId, PlaygroundPrincipal viewer);
}
