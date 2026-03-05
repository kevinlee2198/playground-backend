package com.wilton.playground.notification.controller.dto;

public class UpdateChatRoomMemberRoleResponseGraphQLDto {
    private ChatRoomMemberGraphQLDto member;
    private ChatRoomMemberGraphQLDto previousOwner;

    public ChatRoomMemberGraphQLDto getMember() {
        return member;
    }

    public void setMember(ChatRoomMemberGraphQLDto member) {
        this.member = member;
    }

    public ChatRoomMemberGraphQLDto getPreviousOwner() {
        return previousOwner;
    }

    public void setPreviousOwner(ChatRoomMemberGraphQLDto previousOwner) {
        this.previousOwner = previousOwner;
    }
}
