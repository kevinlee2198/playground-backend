package com.wilton.playground.user.exception;

import com.wilton.playground.user.domain.FriendshipStatus;

public class FriendshipAlreadyExistsException extends RuntimeException {

    private final FriendshipStatus currentStatus;

    public FriendshipAlreadyExistsException(FriendshipStatus currentStatus) {
        super("Friendship already exists with status: " + currentStatus);
        this.currentStatus = currentStatus;
    }

    public FriendshipStatus getCurrentStatus() {
        return currentStatus;
    }
}
