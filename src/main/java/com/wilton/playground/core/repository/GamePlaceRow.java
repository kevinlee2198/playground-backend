package com.wilton.playground.core.repository;

import com.wilton.playground.common.domain.geo.Place;
import com.wilton.playground.common.shared.GameStatus;
import java.time.Instant;

public interface GamePlaceRow {

    Long getId();

    GameStatus getGameStatus();

    Instant getStartDate();

    Instant getEndDate();

    Instant getStartedAt();

    Place getPlace();
}
