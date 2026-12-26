package com.wilton.playground.core.service.dto.event;

public record GameChangedEvent(Long gameId) implements GameSubscriptionEvent {}
