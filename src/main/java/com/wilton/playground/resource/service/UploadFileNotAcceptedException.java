package com.wilton.playground.resource.service;

import com.wilton.playground.common.exception.InputException;

public class UploadFileNotAcceptedException extends InputException {

    public UploadFileNotAcceptedException() {
        super("This file can't be uploaded here.");
    }
}
