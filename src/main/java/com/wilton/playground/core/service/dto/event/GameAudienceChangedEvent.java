package com.wilton.playground.core.service.dto.event;

public record GameAudienceChangedEvent(Long gameId) implements GameSubscriptionEvent {}
