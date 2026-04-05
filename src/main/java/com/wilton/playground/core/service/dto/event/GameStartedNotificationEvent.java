package com.wilton.playground.core.service.dto.event;

import java.util.List;

public record GameStartedNotificationEvent(Long gameId, List<String> recipientIds) {}
