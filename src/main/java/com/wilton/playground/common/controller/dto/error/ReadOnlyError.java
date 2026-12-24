package com.wilton.playground.common.controller.dto.error;

public record ReadOnlyError(ReadOnlySubject subject) {

    public String message() {
        return "Read-only: the target, or something it belongs to, is archived or closed.";
    }
}
