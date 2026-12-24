package com.wilton.playground.common.exception;

import java.util.List;

/** The input of a mutation breaks one or more rules; nothing was saved. */
public class InputViolationsException extends RuntimeException {

    private final List<InputViolation> violations;

    public InputViolationsException(List<InputViolation> violations) {
        super("The input breaks one or more rules");
        this.violations = List.copyOf(violations);
    }

    public List<InputViolation> getViolations() {
        return violations;
    }
}
