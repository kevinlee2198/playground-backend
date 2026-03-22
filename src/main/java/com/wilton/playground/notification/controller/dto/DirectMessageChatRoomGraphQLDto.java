package com.wilton.playground.notification.controller.dto;

import java.util.Set;

public class DirectMessageChatRoomGraphQLDto extends ChatRoomGraphQLDto {
    private Set<String> memberUserIds;

    public Set<String> getMemberUserIds() {
        return memberUserIds;
    }

    public void setMemberUserIds(Set<String> memberUserIds) {
        this.memberUserIds = memberUserIds;
    }
}
