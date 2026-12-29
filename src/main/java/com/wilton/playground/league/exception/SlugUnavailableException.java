package com.wilton.playground.league.exception;

import com.wilton.playground.common.exception.InputException;

public class SlugUnavailableException extends InputException {

    public SlugUnavailableException() {
        super("No slug is left for this name");
    }
}
