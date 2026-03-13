package com.wilton.playground.notification.service.dto;

public abstract sealed class SendChatMessageRequest permits SendTextChatMessageRequest, SendMediaChatMessageRequest {
    private Long chatRoomId;
    private Long replyToId;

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
