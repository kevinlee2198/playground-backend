package com.wilton.playground.notification.service.dto.event;

import com.wilton.playground.common.shared.ChatRoomRole;
import java.time.Instant;

public final class ChatRoomMemberAddedEvent extends AbstractChatEvent {
    private Long chatRoomMemberId;
    private Long userId;
    private ChatRoomRole role;
    private Instant joinedDate;

    public Long getChatRoomMemberId() {
        return chatRoomMemberId;
    }

    public void setChatRoomMemberId(Long chatRoomMemberId) {
        this.chatRoomMemberId = chatRoomMemberId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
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
