package com.wilton.playground.notification.service.dto.event;

public sealed interface ChatRoomEvent extends ChatEvent
        permits ChatMessageEvent, ChatRoomMemberAddedEvent, ChatRoomMemberRemovedEvent, ChatRoomReadEvent {
    Long chatRoomId();
}
