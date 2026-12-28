package com.wilton.playground.core.service.dto.event;

import java.util.List;
import java.util.UUID;

public record GameStartedNotificationEvent(UUID eventId, Long gameId, List<Long> recipientIds) {}
