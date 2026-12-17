package com.wilton.playground.notification.controller.dto.event;

import com.wilton.playground.notification.controller.dto.ChatRoomMemberGraphQLDto;

public class ChatRoomMemberAddedEventGraphQLDto extends AbstractChatEventGraphQLDto {
    private ChatRoomMemberGraphQLDto member;

    public ChatRoomMemberGraphQLDto getMember() {
        return member;
    }

    public void setMember(ChatRoomMemberGraphQLDto member) {
        this.member = member;
    }
}
