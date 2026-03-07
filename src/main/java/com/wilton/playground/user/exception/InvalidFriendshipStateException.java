package com.wilton.playground.user.exception;

import com.wilton.playground.user.domain.FriendshipStatus;

public class InvalidFriendshipStateException extends RuntimeException {

    private final FriendshipStatus currentStatus;

    public InvalidFriendshipStateException(FriendshipStatus currentStatus) {
        super("Invalid operation for friendship with status: " + currentStatus);
        this.currentStatus = currentStatus;
    }

    public FriendshipStatus getCurrentStatus() {
        return currentStatus;
    }
}
