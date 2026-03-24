package com.wilton.playground.core.service.exception;

public class DuplicateMediaException extends RuntimeException {
    private final Long existingGameMediaId;

    public DuplicateMediaException(String message, Long existingGameMediaId) {
        super(message);
        this.existingGameMediaId = existingGameMediaId;
    }

    public Long getExistingGameMediaId() {
        return existingGameMediaId;
    }
}
