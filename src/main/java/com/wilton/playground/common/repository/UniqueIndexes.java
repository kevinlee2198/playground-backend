package com.wilton.playground.common.repository;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

public final class UniqueIndexes {

    private UniqueIndexes() {}

    /** Whether saving failed on this index: for the index of a {@code requestId}, the same request was just saved. */
    public static boolean isViolated(String index, DataIntegrityViolationException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return index.equals(violation.getConstraintName());
            }
        }
        return false;
    }
}
