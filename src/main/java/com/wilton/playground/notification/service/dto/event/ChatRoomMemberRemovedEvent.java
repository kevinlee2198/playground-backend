package com.wilton.playground.notification.service.dto.event;

import java.time.Instant;

public record ChatRoomMemberRemovedEvent(Long chatRoomId, Long userId, Instant createdDate) implements ChatEvent {}
