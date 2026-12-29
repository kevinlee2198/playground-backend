package com.wilton.playground.core.repository;

/** One row for each player of a side, and one without a player for a side that has none. */
public interface SideRosterRow {

    Long getSideId();

    Long getGameId();

    Long getPlayerId();

    /** Null for a player without an account, and where there is no player. */
    Long getUserId();
}
