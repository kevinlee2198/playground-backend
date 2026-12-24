package com.wilton.playground.common.controller.dto.error;

public record NotAllowedError(NotAllowedReason reason) {

    public String message() {
        return "The caller may not do this.";
    }
}
