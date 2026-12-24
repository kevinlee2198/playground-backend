package com.wilton.playground.common.controller.dto.error;

public record RefusedError(String reference) {

    public String message() {
        return "This can't be done now";
    }
}
