package com.wilton.playground.notification.service.dto.event;

import com.wilton.playground.notification.domain.ChatRoomMember;

public final class ChatRoomMemberAddedEvent extends AbstractChatEvent {
    private ChatRoomMember chatRoomMember;

    public ChatRoomMember getChatRoomMember() {
        return chatRoomMember;
    }

    public void setChatRoomMember(ChatRoomMember chatRoomMember) {
        this.chatRoomMember = chatRoomMember;
    }
}
