package com.wilton.playground.core.controller.dto.event;

import com.wilton.playground.common.shared.AthleteStats;
import com.wilton.playground.common.shared.StatCategory;
import java.util.List;

public record GameStatsChangedEventGraphQLDto(StatCategory category, List<? extends AthleteStats> rows)
        implements GameSubscriptionEventGraphQLDto {}
