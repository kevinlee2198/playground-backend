package com.wilton.playground.common.controller.dto.error;

public record InputError(String reference) {

    public String message() {
        return "Check what you entered";
    }
}
