package com.wilton.playground.core.exception;

import com.wilton.playground.common.exception.RefusedException;

public class HiddenUserNotFoundException extends RefusedException {

    public HiddenUserNotFoundException() {
        super("No one on this team matches that hidden player.");
    }
}
