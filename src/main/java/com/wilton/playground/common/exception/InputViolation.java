package com.wilton.playground.common.exception;

import com.wilton.playground.common.shared.ViolationCode;
import java.time.LocalDate;
import java.util.List;

/**
 * One broken rule. The path starts at the mutation's {@code input}; list positions are zero-based decimal strings.
 * A limit that does not apply is null.
 */
public record InputViolation(
        List<String> path, ViolationCode code, Double min, Double max, LocalDate earliest, LocalDate latest) {

    public InputViolation {
        path = List.copyOf(path);
    }

    public InputViolation(List<String> path, ViolationCode code) {
        this(path, code, null, null, null, null);
    }

    public static InputViolation atLeast(List<String> path, ViolationCode code, double min) {
        return new InputViolation(path, code, min, null, null, null);
    }

    public static InputViolation atMost(List<String> path, ViolationCode code, double max) {
        return new InputViolation(path, code, null, max, null, null);
    }

    public static InputViolation between(List<String> path, ViolationCode code, double min, double max) {
        return new InputViolation(path, code, min, max, null, null);
    }
}
