package com.wilton.playground.core.service;

/** A kind of core game write, which {@link GameWriteGate#REFUSED_WHEN_PARENT_ARCHIVED} refuses or lets through. */
public enum GameWriteKind {
    /** {@code updateGame}. */
    EDIT,
    /** {@code deleteGame}. */
    DELETE,
    /** {@code startGame}. */
    START,
    /** {@code endGame}. */
    END,
    /** {@code cancelGame}. */
    CANCEL,
    /** {@code finalizeGameResults}. */
    FINALIZE,
    /** {@code unfinalizeGameResults}. */
    UNFINALIZE,
    /** {@code updateGameParticipant} and {@code updateGameParticipants} with scores (participant metadata). */
    SCORES,
    /** The statistic saves: {@code save<Sport>Stats} and {@code save<Sport>StatsBulk}. */
    STATS,
    /**
     * Changing who is on the game: {@code addGameParticipant(s)}, {@code updateGameParticipant(s)} with a name,
     * description or users, {@code addUser(s)ToTeamInstance}, {@code addGuestToTeamInstance},
     * {@code removeUser(s)FromTeamInstance} and {@code removeGameParticipant(s)}.
     */
    ROSTER,
    /** {@code sendGameInvitation} and {@code sendGameInvitations}. */
    INVITE
}
