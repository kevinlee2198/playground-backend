package com.wilton.playground.notification.service.dto.event;

import java.time.Instant;

public sealed interface ChatEvent
        permits ChatMessageEvent, ChatRoomMemberAddedEvent, ChatRoomMemberRemovedEvent, ChatRoomReadEvent {
    Long chatRoomId();

    Instant createdDate();
}
