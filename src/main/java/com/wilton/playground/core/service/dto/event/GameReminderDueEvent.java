package com.wilton.playground.core.service.dto.event;

import com.wilton.playground.core.domain.GameReminderKind;
import java.util.UUID;

public record GameReminderDueEvent(UUID eventId, Long gameId, GameReminderKind kind) {

    public GameReminderDueEvent(Long gameId, GameReminderKind kind) {
        this(UUID.randomUUID(), gameId, kind);
    }
}
