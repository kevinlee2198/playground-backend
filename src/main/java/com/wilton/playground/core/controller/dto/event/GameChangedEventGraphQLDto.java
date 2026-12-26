package com.wilton.playground.core.controller.dto.event;

import com.wilton.playground.core.controller.dto.GameGraphQLDto;

public record GameChangedEventGraphQLDto(GameGraphQLDto game) implements GameSubscriptionEventGraphQLDto {}
