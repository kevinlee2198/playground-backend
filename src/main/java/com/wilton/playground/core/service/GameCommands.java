package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.time.LocalDateTime;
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
     * failed. Locks the games in ascending id order. Tells open game pages of each cancel after commit, but
     * publishes no application event: telling the people of the games is up to the caller.
     *
     * <p>Precondition: the caller holds the owner row lock. Pass ids from a scalar query, so that no {@code Game} is
     * loaded before the locked load.
     *
     * @param archivedAt the archive's instant; only games starting strictly after it are cancelled
     * @return the cancelled ids, in ascending order
     */
    List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt);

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

    /**
     * Puts a CANCELLED game on again at the time it had, with the answers its people gave. Who waits gets a place that
     * came free meanwhile. Refused with a {@code WrongStateException} once its start has passed.
     */
    Game resume(LockedGame locked, Long actorId);

    /**
     * Puts a CANCELLED game that was never played on again at another time, also when its old start has passed. On
     * another day everybody is asked again. Its people hear of it once. Refused with a {@code WrongStateException} when
     * a result was reported for it, and with an {@code InputNotAcceptedException} when the new start is not ahead.
     */
    Game resumeAndMove(LockedGame locked, Long actorId, LocalDateTime localStart);

    /** Deletes the games with everything that belongs to them. Their files go after commit. Tells nobody. */
    void deleteGames(List<LockedGame> locked);
}
