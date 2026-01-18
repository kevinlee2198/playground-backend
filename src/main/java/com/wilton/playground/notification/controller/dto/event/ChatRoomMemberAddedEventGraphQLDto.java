package com.wilton.playground.notification.controller.dto.event;

public class ChatRoomMemberAddedEventGraphQLDto extends AbstractChatEventGraphQLDto {
    private Long chatRoomMemberId;

    public Long getChatRoomMemberId() {
        return chatRoomMemberId;
    }

    public void setChatRoomMemberId(Long chatRoomMemberId) {
        this.chatRoomMemberId = chatRoomMemberId;
    }
}
