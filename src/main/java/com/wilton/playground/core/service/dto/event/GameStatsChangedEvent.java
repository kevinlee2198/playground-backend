package com.wilton.playground.core.service.dto.event;

import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.StatCategory;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;

public record GameStatsChangedEvent(
        Long gameId, Instant occurredAt, StatCategory category, Supplier<List<? extends PlayerStats>> rows)
        implements GameSubscriptionEvent {}
