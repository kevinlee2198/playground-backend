package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class PlayerNotAddableException extends RefusedException {

    public PlayerNotAddableException() {
        super("These accounts can't be added to this game.");
    }
}
