package com.wilton.playground.notification.service.impl;

import com.wilton.playground.common.shared.ChatRoomRole;
import com.wilton.playground.notification.domain.ChatRoom;
import com.wilton.playground.notification.domain.DirectMessageChatRoom;
import com.wilton.playground.notification.domain.GroupChatRoom;
import org.hibernate.Hibernate;

record ChatState(
        Kind kind, boolean closed, boolean mayChatWithTheOther, ChatRoomRole viewerRole, ChatRoomRole memberRole) {

    enum Kind {
        DIRECT,
        GROUP,
        OF_A_LEAGUE_OR_GROUP;

        static Kind of(ChatRoom room) {
            return switch (Hibernate.unproxy(room, ChatRoom.class)) {
                case DirectMessageChatRoom _ -> DIRECT;
                case GroupChatRoom _ -> GROUP;
                default -> OF_A_LEAGUE_OR_GROUP;
            };
        }
    }
}
