package com.wilton.playground.core.controller.dto.event;

import com.wilton.playground.core.controller.dto.GameGraphQLDto;

public record GameSubscriptionStartedEventGraphQLDto(GameGraphQLDto game) implements GameSubscriptionEventGraphQLDto {}
