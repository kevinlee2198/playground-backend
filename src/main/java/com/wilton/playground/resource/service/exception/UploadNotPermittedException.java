package com.wilton.playground.resource.service.exception;

import com.wilton.playground.common.exception.RefusedException;

public class UploadNotPermittedException extends RefusedException {

    public UploadNotPermittedException() {
        super("You don't have permission to change this.");
    }
}
