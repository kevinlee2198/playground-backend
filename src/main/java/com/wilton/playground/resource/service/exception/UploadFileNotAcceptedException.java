package com.wilton.playground.resource.service.exception;

import com.wilton.playground.common.exception.InputException;

public class UploadFileNotAcceptedException extends InputException {

    public UploadFileNotAcceptedException() {
        super("A file of this type or size can't be uploaded here.");
    }
}
