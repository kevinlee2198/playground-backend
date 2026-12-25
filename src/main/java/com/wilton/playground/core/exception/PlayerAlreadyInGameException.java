package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.InputException;

public class PlayerAlreadyInGameException extends InputException {

    public PlayerAlreadyInGameException() {
        super("Someone is already on another side of this game");
    }
}
