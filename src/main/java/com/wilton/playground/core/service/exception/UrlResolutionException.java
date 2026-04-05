package com.wilton.playground.core.service.exception;

import com.wilton.playground.core.domain.UrlResolutionErrorCode;

public class UrlResolutionException extends RuntimeException {
    private final UrlResolutionErrorCode errorCode;

    public UrlResolutionException(String message, UrlResolutionErrorCode errorCode) {
        super(message);
        this.errorCode = errorCode;
    }

    public UrlResolutionErrorCode getErrorCode() {
        return errorCode;
    }
}
