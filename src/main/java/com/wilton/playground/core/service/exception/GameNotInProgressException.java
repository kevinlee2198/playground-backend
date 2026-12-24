package com.wilton.playground.core.service.exception;

import com.wilton.playground.common.exception.RefusedException;

public class GameNotInProgressException extends RefusedException {

    public GameNotInProgressException() {
        super("Media can only be added to a game that is in progress, complete or finalized");
    }
}
