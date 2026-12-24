package com.wilton.playground.resource.service;

import com.wilton.playground.common.exception.InputException;

public class UploadContentMismatchException extends InputException {

    public UploadContentMismatchException() {
        super("The uploaded file is not an allowed format for this upload.");
    }
}
