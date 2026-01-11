package com.wilton.playground.notification.controller.dto;

public class AddChatRoomMemberResponseGraphQLDto {
    private ChatRoomMemberGraphQLDto member;

    public ChatRoomMemberGraphQLDto getMember() {
        return member;
    }

    public void setMember(ChatRoomMemberGraphQLDto member) {
        this.member = member;
    }
}
