package com.wilton.playground.core.service;

import com.wilton.playground.common.exception.InputNotAcceptedException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.service.dto.CreateGameRequest;
import com.wilton.playground.core.service.dto.GamesMoved;
import com.wilton.playground.core.service.dto.GamesToSchedule;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.time.LocalDate;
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
     * Makes all these games of a season or none, without an owner, each with the persons of its two teams; somebody on
     * both plays at home. Tells nobody. The caller holds the lock of the season, and has checked that the teams are its.
     *
     * @return the ids of the games, in the order of the rows
     * @throws InputNotAcceptedException if one starts in the past, or has a court but no place
     */
    List<Long> scheduleGames(GamesToSchedule schedule);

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

    /** Gives each of these persons a place on this side, unless their account has one in the game already. */
    void put(LockedGame locked, GameSide side, Collection<Person> persons);

    /**
     * Gives somebody who joined a league team a place in its games that are open to the roster: ahead, also if
     * cancelled, and without a result, a score or a number. Whoever has a place in such a game keeps it as it is. Like
     * the three commands below, it locks the games itself; the caller holds the lock of the league.
     */
    void joined(Long leagueTeamId, Person person);

    /**
     * Takes somebody who left a league team off its side in the games that are open to the roster. If they still play
     * for the other side's team, they change to that side.
     */
    void left(Long leagueTeamId, Person person, Set<Long> stillOnLeagueTeamIds);

    /** Takes somebody out of all games of the league that are open to the roster, also where they were a stand-in. */
    void leftLeague(Long leagueId, Person person);

    /**
     * Gives an account's own row the places of a name it takes, in the games ahead and in cancelled ones. Where the
     * account has a place of its own already, one of the two goes: the account's if it only waits or was only asked
     * and the name plays, otherwise the name's. Games that were played keep the name's place. Call it before the name
     * has the account, and after {@link #left} for the teams the account is not on.
     *
     * @throws WrongStateException if both were in the same game that was played
     */
    void sameAccount(Person from, Person to);

    /** Tells the open pages of all games somebody is in, who shows as somebody else now. */
    void personLooksDifferent(Person person);

    /** Tells the open pages of all games of a league team, whose sides show its new name or color. */
    void teamLooksDifferent(Long leagueTeamId);

    Game resume(LockedGame locked, Long actorId);

    Game resumeAndMove(LockedGame locked, Long actorId, LocalDateTime localStart);

    /**
     * Cancels all these games, or none. One that is cancelled already stays as it is, with its own reason. Tells open
     * game pages after commit, but publishes no application event: telling the people of the games is up to the caller.
     *
     * @return the games that were not cancelled before
     * @throws InvalidGameStatusTransitionException if one was started or is over
     */
    List<Game> cancel(List<LockedGame> locked, String reason);

    /**
     * Moves all these games to another day, or none: each keeps its clock time, its place and how long it takes, and a
     * cancelled one is on again. Tells open game pages after commit, but publishes no application event: telling the
     * people of the games is up to the caller.
     *
     * @throws WrongStateException if one was started, is over, or has a result, a score or a number
     * @throws InputNotAcceptedException if one would start in the past
     */
    GamesMoved moveToDay(List<LockedGame> locked, Long actorId, LocalDate day);

    /**
     * Locks these games like {@link GameWriteGate#lockForWrite} and returns those that are open to the roster: ahead,
     * also if cancelled, and without a result, a score or a number.
     */
    List<LockedGame> lockOpenToTheRoster(Collection<Long> gameIds);

    /** Deletes the games with everything that belongs to them. Their files go after commit. Tells nobody. */
    void deleteGames(List<LockedGame> locked);
}
