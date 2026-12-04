package com.wilton.playground.resource.service.exception;

public class UploadNotPermittedException extends RuntimeException {

    public UploadNotPermittedException() {
        super("You don't have permission to change this.");
    }
}
