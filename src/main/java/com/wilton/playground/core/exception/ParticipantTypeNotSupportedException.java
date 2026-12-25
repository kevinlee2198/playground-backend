package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class ParticipantTypeNotSupportedException extends RefusedException {

    public ParticipantTypeNotSupportedException() {
        super("This kind of participant does not fit the game");
    }
}
