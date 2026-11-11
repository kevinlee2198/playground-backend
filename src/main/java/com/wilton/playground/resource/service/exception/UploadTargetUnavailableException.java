package com.wilton.playground.resource.service.exception;

/** The upload target exists and is visible, but is in a lifecycle state that does not accept changes. */
public class UploadTargetUnavailableException extends RuntimeException {

    private final String code;

    public UploadTargetUnavailableException(String code) {
        super("Upload target is not accepting changes: " + code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
