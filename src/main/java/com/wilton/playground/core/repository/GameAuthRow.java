package com.wilton.playground.core.repository;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;

/**
 * A game's state that a roster permission check reads, from {@link GameRepository#findAuthRowsByIdIn}. The accessors
 * are in the same order as {@code GameAuthScope}'s fields.
 */
public interface GameAuthRow {

    Long getId();

    GameStatus getGameStatus();

    GameVisibility getVisibility();

    Long getLeagueId();

    Long getGroupId();
}
