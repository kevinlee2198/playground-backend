package com.wilton.playground.core.service.dto.event;

import com.wilton.playground.common.shared.AthleteStats;
import com.wilton.playground.common.shared.StatCategory;
import java.util.List;
import java.util.function.Supplier;

public record GameStatsChangedEvent(Long gameId, StatCategory category, Supplier<List<? extends AthleteStats>> rows)
        implements GameSubscriptionEvent {}
