package com.wilton.playground.notification.exception;

import com.wilton.playground.common.notification.ChatRoomRole;

public class InvalidRoleTransitionException extends RuntimeException {

    private final ChatRoomRole currentRole;
    private final ChatRoomRole requestedRole;

    public InvalidRoleTransitionException(String message, ChatRoomRole currentRole, ChatRoomRole requestedRole) {
        super(message);
        this.currentRole = currentRole;
        this.requestedRole = requestedRole;
    }

    public ChatRoomRole getCurrentRole() {
        return currentRole;
    }

    public ChatRoomRole getRequestedRole() {
        return requestedRole;
    }
}
