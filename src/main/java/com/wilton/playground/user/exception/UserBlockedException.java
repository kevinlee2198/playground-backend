package com.wilton.playground.user.exception;

import com.wilton.playground.common.exception.RefusedException;

public class UserBlockedException extends RefusedException {

    public UserBlockedException() {
        super("Cannot send invitation: this person is blocked or has blocked you");
    }
}
