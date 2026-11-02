package com.wilton.playground.resource.service.exception;

/** The caller can see the upload target but may not upload to it. */
public class UploadNotPermittedException extends RuntimeException {

    public UploadNotPermittedException() {
        super("You cannot upload to this target");
    }
}
