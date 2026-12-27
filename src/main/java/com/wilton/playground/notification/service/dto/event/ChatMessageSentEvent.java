package com.wilton.playground.notification.service.dto.event;

import java.time.Instant;

public record ChatMessageSentEvent(Long chatRoomId, Long chatMessageId, Instant createdDate)
        implements ChatMessageEvent {}
