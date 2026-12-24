package com.wilton.playground.resource.service.exception;

import com.wilton.playground.common.exception.RefusedException;

public class UploadTargetNotFoundException extends RefusedException {

    public UploadTargetNotFoundException() {
        super("Upload target not found");
    }
}
