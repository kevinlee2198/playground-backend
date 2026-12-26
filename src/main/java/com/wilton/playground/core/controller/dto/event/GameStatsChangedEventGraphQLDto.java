package com.wilton.playground.core.controller.dto.event;

import com.wilton.playground.common.shared.PlayerStats;
import com.wilton.playground.common.shared.StatCategory;
import java.time.Instant;
import java.util.List;

public record GameStatsChangedEventGraphQLDto(
        Long gameId, Instant occurredAt, StatCategory category, List<? extends PlayerStats> rows)
        implements GameSubscriptionEventGraphQLDto {}
