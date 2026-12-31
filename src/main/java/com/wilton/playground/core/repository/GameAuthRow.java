package com.wilton.playground.core.repository;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.GameVisibility;
import java.time.Instant;

public interface GameAuthRow {

    Long getId();

    GameStatus getGameStatus();

    GameVisibility getAudience();

    Long getLeagueId();

    Long getGroupId();

    Instant getResultRecordedAt();

    String getShareToken();
}
