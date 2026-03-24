package com.wilton.playground.core.service.exception;

public class GameNotInProgressException extends RuntimeException {
    public GameNotInProgressException(String message) {
        super(message);
    }
}
