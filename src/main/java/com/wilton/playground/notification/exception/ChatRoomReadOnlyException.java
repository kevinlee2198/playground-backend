package com.wilton.playground.notification.exception;

public class ChatRoomReadOnlyException extends RuntimeException {

    private final Long chatRoomId;

    public ChatRoomReadOnlyException(Long chatRoomId) {
        super("This chat room is read-only");
        this.chatRoomId = chatRoomId;
    }

    public Long getChatRoomId() {
        return chatRoomId;
    }
}
