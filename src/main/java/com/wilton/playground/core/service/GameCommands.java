package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Changes of games that another module decides on. A command asks no permission: the caller has asked. It runs only
 * inside the caller's transaction.
 */
public interface GameCommands {

    /**
     * @param regulars the accounts' own persons, who are in at once: the first ones while there are places, the rest wait
     */
    Game createWithoutAnOwner(CreateGameRequest request, List<Person> regulars);

    /**
     * Cancels, for an owner's archive, each game in {@code gameIds} that is SCHEDULED and starts after {@code
     * archivedAt}, decided from the locked rows: a game that changed after the caller read its id is skipped, never
     * failed. Locks the games in ascending id order. Tells open game pages of each cancel after commit, with no
     * application event, so this notifies nobody.
     *
     * <p>Precondition: the caller holds the owner row lock. Pass ids from a scalar query, so that no {@code Game} is
     * loaded before the locked load.
     *
     * @param archivedAt the archive's instant; only games starting strictly after it are cancelled
     * @return the cancelled ids, in ascending order
     */
    List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt);

    /**
     * Moves the series' games that are SCHEDULED, start later than now and are still where the series was, decided from
     * the locked rows: a game that somebody moved to another place stays there. For a new place, a game on another
     * court of the old one follows too; if only the court changes, it keeps its own. Locks the games in ascending id
     * order, keeps their clock time in a new zone, and tells their open pages and their athletes.
     *
     * <p>Precondition: the caller holds the share lock on the series' group and then the lock on the series, and has
     * loaded none of the games in this transaction.
     *
     * @param before the series' place until now, or null
     * @param after the series' new place, or null
     * @param timeZone the zone the games get, or null if each keeps its own
     */
    void moveWithSeries(Long seriesId, Place before, Place after, String timeZone, Long actorId);

    /**
     * Gives a side this name, this color and these members. Whoever is not in {@code userIds} is taken off, whoever is
     * new to the game is added; somebody who plays for the other side stays there. The place of a member who stays and
     * the side's guests without an account are not touched. Tells the open pages of the game after commit if anything
     * changed. Refused with a {@code WrongStateException} when anybody in the game, on either side, has a number,
     * because the numbers of whoever is taken off would go with them.
     *
     * <p>Precondition: the side is one of the locked game, and the caller has not loaded it in this transaction. The
     * caller has refused an archived league or group.
     *
     * @param userIds the accounts that belong on the side; empty for none
     */
    GameSide refreshSide(LockedGame locked, Long sideId, String name, String color, Set<Long> userIds);

    /** Deletes the games with everything that belongs to them. Their files go after commit. Tells nobody. */
    void deleteGames(List<LockedGame> locked);
}
