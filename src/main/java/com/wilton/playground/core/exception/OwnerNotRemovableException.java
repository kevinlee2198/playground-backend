package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class OwnerNotRemovableException extends RefusedException {

    public OwnerNotRemovableException() {
        super("The owner of a game cannot be removed");
    }
}
