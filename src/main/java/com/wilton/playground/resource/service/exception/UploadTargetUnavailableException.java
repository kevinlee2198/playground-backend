package com.wilton.playground.resource.service.exception;

import com.wilton.playground.common.exception.RefusedException;

public class UploadTargetUnavailableException extends RefusedException {

    public UploadTargetUnavailableException() {
        super("Upload target is not accepting changes");
    }
}
