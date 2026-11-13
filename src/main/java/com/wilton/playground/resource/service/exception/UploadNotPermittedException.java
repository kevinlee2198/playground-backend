package com.wilton.playground.resource.service.exception;

/** The caller can see the upload target but may not change its file (upload, confirm or remove). */
public class UploadNotPermittedException extends RuntimeException {

    public UploadNotPermittedException() {
        super("You don't have permission to change this.");
    }
}
