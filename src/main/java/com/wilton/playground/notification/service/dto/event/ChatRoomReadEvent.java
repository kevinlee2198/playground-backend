package com.wilton.playground.notification.service.dto.event;

import java.time.Instant;

public record ChatRoomReadEvent(Long chatRoomId, Long userId, Instant createdDate) implements ChatEvent {}
