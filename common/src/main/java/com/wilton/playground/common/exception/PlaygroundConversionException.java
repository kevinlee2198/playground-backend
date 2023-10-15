package com.wilton.playground.common.exception;

import org.springframework.core.convert.ConversionException;

public class PlaygroundConversionException extends ConversionException {
    public PlaygroundConversionException(String message) {
        super(message);
    }
}
