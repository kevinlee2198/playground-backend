package com.wilton.playground.notification.service.dto.event;

import java.time.Instant;

public interface ChatEvent {
    Long getChatRoomId();

    Instant getCreatedDate();
}
