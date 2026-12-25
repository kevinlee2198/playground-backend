package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class ParticipantBatchException extends RefusedException {

    public ParticipantBatchException() {
        super("These participants cannot be changed together");
    }
}
