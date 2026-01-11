package com.wilton.playground.notification.controller.dto;

import com.wilton.playground.common.notification.ChatRoomRole;
import java.time.Instant;

public class ChatRoomMemberGraphQLDto {
    private String userId;
    private ChatRoomRole role;
    private Instant joinedDate;

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public ChatRoomRole getRole() {
        return role;
    }

    public void setRole(ChatRoomRole role) {
        this.role = role;
    }

    public Instant getJoinedDate() {
        return joinedDate;
    }

    public void setJoinedDate(Instant joinedDate) {
        this.joinedDate = joinedDate;
    }
}
