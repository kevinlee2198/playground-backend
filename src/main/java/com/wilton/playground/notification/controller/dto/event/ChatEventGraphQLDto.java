package com.wilton.playground.notification.controller.dto.event;

import java.time.Instant;

public interface ChatEventGraphQLDto {
    Long getChatRoomId();

    Instant getCreatedDate();
}
