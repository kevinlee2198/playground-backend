package com.wilton.playground.core.repository;

import java.time.Instant;

public interface ParticipantAuthRow {

    Long getGameId();

    Long getUserId();

    Instant getVacatedAt();
}
