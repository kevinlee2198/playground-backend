package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameCompleteException extends RefusedException {

    public GameCompleteException() {
        super("This game is complete and cannot accept new invitations");
    }
}
