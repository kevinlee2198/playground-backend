package com.wilton.playground.core.service;

/**
 * Takes an account off its games ahead, cancelled ones included, whatever its answer: with the guests it brought and its
 * invitation. The waiting list moves up. A command asks no permission: the caller has asked. It runs only inside the
 * caller's transaction, which has loaded none of the games. It locks the games in ascending id order and tells their
 * open pages.
 */
public interface GameDepartures {

    /** Precondition: the caller holds the lock on the group. */
    void leaveGamesOfGroup(Long groupId, Long userId);

    void leaveAllGames(Long userId);
}
