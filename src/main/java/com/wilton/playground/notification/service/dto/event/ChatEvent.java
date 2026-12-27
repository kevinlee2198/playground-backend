package com.wilton.playground.notification.service.dto.event;

import java.time.Instant;

public sealed interface ChatEvent permits ChatMessageEvent, ChatRoomMemberAddedEvent, ChatRoomMemberRemovedEvent {
    Long chatRoomId();

    Instant createdDate();
}
