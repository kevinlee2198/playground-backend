package com.wilton.playground.notification.service;

public sealed interface ChatQuestion {

    Long chatRoomId();

    record OfChat(Long chatRoomId, ChatAction action) implements ChatQuestion {}

    record OfMember(Long chatRoomId, Long memberUserId, ChatMemberAction action) implements ChatQuestion {}

    static ChatQuestion ofChat(Long chatRoomId, ChatAction action) {
        return new OfChat(chatRoomId, action);
    }

    static ChatQuestion ofMember(Long chatRoomId, Long memberUserId, ChatMemberAction action) {
        return new OfMember(chatRoomId, memberUserId, action);
    }
}
