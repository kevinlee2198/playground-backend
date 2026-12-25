package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class PlayerLeftGameException extends RefusedException {

    public PlayerLeftGameException() {
        super("These accounts removed themselves from this game.");
    }
}
