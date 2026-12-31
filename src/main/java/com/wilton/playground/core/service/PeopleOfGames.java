package com.wilton.playground.core.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface PeopleOfGames {

    /**
     * The accounts that a change of these games concerns, each with the ids of its games in ascending order: who is in,
     * waits, or is asked and has not answered, as somebody with a place, with an invitation or in the game's group. Who
     * said that they cannot come is there only for a game with another start.
     */
    Map<Long, List<Long>> gameIdsByAccount(Collection<Long> gameIds, Collection<Long> gameIdsWithAnotherStart);

    /**
     * The accounts that are asked about this game, by their group or as somebody with a place, and have not answered.
     * Without those who were invited to this one game.
     */
    Set<Long> accountsWithoutAnAnswer(Long gameId);

    Set<Long> accountsWaiting(Long gameId);

    /**
     * Who has to know that this athlete cannot come on the last day: outside a league everybody who runs the game, in a
     * league the captain of the athlete's side. Empty when the captain has no place on that side.
     */
    Set<Long> accountsToTellOfALateDropOut(Long gameId, Long athleteUserId);

    /** Each account with those of its games that it may see now. Who may see none of them is missing. */
    Map<Long, List<Long>> withGamesTheyMaySee(Map<Long, List<Long>> gameIdsByAccount);
}
