package com.wilton.playground.core.service.dto.event;

public record GameSubscriberRoleLostEvent(Long gameId, Long subscriberId) implements GameSubscriptionEvent {}
