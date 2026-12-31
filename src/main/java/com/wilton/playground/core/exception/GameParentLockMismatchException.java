package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameParentLockMismatchException extends RefusedException {

    public GameParentLockMismatchException() {
        super("The game moved to another group just now");
    }
}
