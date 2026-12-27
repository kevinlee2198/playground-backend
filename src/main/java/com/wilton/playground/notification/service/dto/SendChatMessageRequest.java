package com.wilton.playground.notification.service.dto;

import java.util.UUID;

public abstract sealed class SendChatMessageRequest permits SendTextChatMessageRequest, SendMediaChatMessageRequest {
    private UUID requestId;
    private Long chatRoomId;
    private Long replyToId;

    public UUID getRequestId() {
        return requestId;
    }

    public void setRequestId(UUID requestId) {
        this.requestId = requestId;
    }

    public Long getChatRoomId() {
        return chatRoomId;
    }

    public void setChatRoomId(Long chatRoomId) {
        this.chatRoomId = chatRoomId;
    }

    public Long getReplyToId() {
        return replyToId;
    }

    public void setReplyToId(Long replyToId) {
        this.replyToId = replyToId;
    }
}
