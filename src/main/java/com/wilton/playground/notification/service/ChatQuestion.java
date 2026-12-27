package com.wilton.playground.notification.service;

import com.wilton.playground.common.shared.Action;
import java.util.Set;

public record ChatQuestion(Long chatRoomId, Long memberUserId, Action action) {

    private static final Set<Action> ACTIONS_ON_A_CHAT =
            Set.of(Action.SEND_MESSAGE, Action.ADD_MEMBER, Action.MODERATE_MESSAGES, Action.LEAVE);
    private static final Set<Action> ACTIONS_ON_A_MEMBER = Set.of(Action.REMOVE, Action.CHANGE_ROLE);

    public ChatQuestion {
        if (!(memberUserId == null ? ACTIONS_ON_A_CHAT : ACTIONS_ON_A_MEMBER).contains(action)) {
            throw new IllegalArgumentException("This action is not one of a chat, or not one of a member");
        }
    }

    public static ChatQuestion ofChat(Long chatRoomId, Action action) {
        return new ChatQuestion(chatRoomId, null, action);
    }

    public static ChatQuestion ofMember(Long chatRoomId, Long memberUserId, Action action) {
        return new ChatQuestion(chatRoomId, memberUserId, action);
    }
}
