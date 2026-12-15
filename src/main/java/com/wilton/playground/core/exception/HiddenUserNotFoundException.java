package com.wilton.playground.core.exception;

public class HiddenUserNotFoundException extends RuntimeException {

    public HiddenUserNotFoundException() {
        super("No one on this team matches that hidden player.");
    }
}
