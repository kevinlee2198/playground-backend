package com.wilton.playground.common.controller.dto.error;

public record RateLimitedError(String reference) {

    public String message() {
        return "Too many in a short time";
    }
}
