package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class AlreadyParticipantException extends RefusedException {

    public AlreadyParticipantException() {
        super("This person is already a participant in this game");
    }
}
