package com.wilton.playground.core.controller.dto.event;

public sealed interface GameSubscriptionEventGraphQLDto
        permits GameSubscriptionStartedEventGraphQLDto, GameChangedEventGraphQLDto, GameStatsChangedEventGraphQLDto {}
