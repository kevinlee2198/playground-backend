package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.exception.InputViolation;
import java.util.List;

public record InputViolationsError(List<InputViolation> violations) {

    public InputViolationsError {
        violations = List.copyOf(violations);
    }

    public String message() {
        return "The input breaks one or more rules. Nothing was saved.";
    }
}
