package com.wilton.playground.core.service.dto.event;

public record GameSubscriptionStartedEvent(Long gameId) implements GameSubscriptionEvent {}
