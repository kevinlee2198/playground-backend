package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.exception.InvalidInputException;

public record InvalidInputError(String message, String field, String code) {

    public static String messageFor(String code) {
        return switch (code) {
            case "NULL_NOT_ALLOWED" -> "This field cannot be cleared.";
            case "MUST_BE_POSITIVE" -> "Must be greater than zero.";
            case "MUST_BE_FUTURE" -> "Must be in the future.";
            case "TARGET_NOT_ACCEPTING_MEDIA" -> "Media can't be added to this game right now.";
            case "TARGET_READ_ONLY" -> "This conversation is read-only.";
            case "UNSUPPORTED_FILE_TYPE" -> "This file type can't be uploaded here.";
            case "FILE_TOO_LARGE" -> "This file is too large.";
            case "TARGET_ARCHIVED" -> "This has been archived and can't be changed.";
            default -> "Invalid value.";
        };
    }

    public static InvalidInputError from(InvalidInputException e) {
        return new InvalidInputError(messageFor(e.getCode()), e.getField(), e.getCode());
    }
}
