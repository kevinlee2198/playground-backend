package com.wilton.playground.core.repository;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;

public interface GameAuthRow {

    Long getId();

    GameStatus getGameStatus();

    GameVisibility getVisibility();

    Long getLeagueId();

    Long getGroupId();
}
