package com.wilton.playground.notification.controller.dto;

import java.util.Set;

public class DirectMessageChatRoomGraphQLDto extends ChatRoomGraphQLDto {
    private Set<Long> memberUserIds;

    public Set<Long> getMemberUserIds() {
        return memberUserIds;
    }

    public void setMemberUserIds(Set<Long> memberUserIds) {
        this.memberUserIds = memberUserIds;
    }
}
