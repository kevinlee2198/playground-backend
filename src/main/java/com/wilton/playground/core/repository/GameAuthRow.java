package com.wilton.playground.core.repository;

import com.wilton.playground.common.shared.GameVisibility;
import java.time.Instant;

public interface GameAuthRow {

    Long getId();

    boolean getResultConfirmed();

    GameVisibility getAudience();

    Long getLeagueId();

    Long getGroupId();

    Instant getResultRecordedAt();

    String getShareToken();
}
