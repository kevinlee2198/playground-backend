package com.wilton.playground.core.service.dto.event;

import java.util.List;

public record AddedToGameNotificationEvent(Long gameId, Long actorId, List<Long> recipientIds) {}
